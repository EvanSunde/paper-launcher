package app.atmos.core.color

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * One continuous answer to "what ink reads on this patch", shared by the clock, the date and glance line
 * and every icon. The two readable ranges overlap through halo support.
 *
 * - **lightness** follows the ground: on deep shadow a light ink can stay soft and tinted; as the ground
 *   brightens it climbs toward white and gives up colour. Dark ink does the mirror image.
 * - **colour** leans toward the patch's own hue as the patch gets more colourful, so ink belongs to what
 *   is behind it rather than to one wallpaper-wide accent.
 * - **halo** (shadow or outline behind the ink) grows smoothly as the achieved contrast falls, and with
 *   texture. It carries the awkward middle greys, so polarity rarely needs to change.
 * - **polarity** (light or dark ink) only flips when the other side is clearly better; between the two
 *   lies a dead zone where the previous choice is kept ([previous]).
 *
 * Luminances are linear (0..1), as contrast is defined.
 */
object AdaptiveInk {
    /** What is behind the ink: darkest, mean and brightest luminance, its colour and how busy it is. */
    data class Ground(
        val lo: Float, val mean: Float, val hi: Float,
        val hue: Float = 0f, val chroma: Float = 0f, val busy: Float = 0f,
    )

    /** OkLCh ink plus the support it needs; [margin] 0..1 is how clearly this polarity won. */
    data class Ink(val light: Boolean, val lightness: Float, val hue: Float, val chroma: Float, val halo: Float, val margin: Float, val contrast: Float)

    private const val WHITE_Y = 0.92f   // OkLab L ≈ 0.97
    private const val BLACK_Y = 0.035f  // OkLab L ≈ 0.33 .. 0.22 region

    /** How much better light ink is than dark (log ratio of worst-case contrasts); > 0 favours light. */
    fun preference(g: Ground): Float {
        val bright = g.hi * 0.55f + g.mean * 0.45f
        val dark = g.lo * 0.55f + g.mean * 0.45f
        val light = (WHITE_Y + 0.05f) / (bright + 0.05f)
        val deep = (dark + 0.05f) / (BLACK_Y + 0.05f)
        return ln(light / deep)
    }

    fun choose(g: Ground, accentHue: Float, accentChroma: Float, previous: Boolean? = null, force: Boolean? = null): Ink {
        val pref = preference(g)
        // Dead zone: near the crossover, keep what was there (the halo covers the difference).
        val light = force ?: if (previous != null && abs(pref) < DEAD_ZONE) previous else pref >= 0f
        val margin = (abs(pref) / 1.2f).coerceIn(0f, 1f)
        val bright = g.hi * 0.55f + g.mean * 0.45f
        val dark = g.lo * 0.55f + g.mean * 0.45f
        val lightness: Float
        val chromaScale: Float
        if (light) {
            val t = smooth(0.015f, 0.32f, bright)
            lightness = 0.865f + 0.12f * t
            chromaScale = 1f - 0.78f * t
        } else {
            val t = smooth(0.62f, 0.12f, dark)
            lightness = 0.40f - 0.19f * t
            chromaScale = 1f - 0.55f * t
        }
        // Colour: from the patch when it has one, else the wallpaper accent.
        val local = smooth(0.02f, 0.11f, g.chroma) * 0.65f
        val hue = mixHue(accentHue, g.hue, local)
        val base = accentChroma * (1f - local) + g.chroma * 1.2f * local
        val chroma = (base * chromaScale).coerceIn(0f, if (light) 0.085f else 0.12f)
        // Achieved contrast with this ink, against the worst side; the halo makes up what is missing.
        val inkY = lightness * lightness * lightness
        val achieved = if (light) (inkY + 0.05f) / (bright + 0.05f) else (dark + 0.05f) / (inkY + 0.05f)
        // Give both polarities the same support near a crossover, including the entire dead zone.
        val support = (smooth(7f, 2.6f, achieved) + g.busy * 0.55f).coerceIn(0f, 1f)
        val halo = max(support, smooth(0.95f, DEAD_ZONE, abs(pref)))
        return Ink(light, lightness, hue, chroma, halo, margin, achieved)
    }

    /** As a Compose colour. */
    fun Ink.color(alpha: Float = 1f) = OkLch(lightness.toDouble(), chroma.toDouble(), hue.toDouble()).toColor(alpha)

    /** Within this band of [preference] the previous polarity is kept. */
    const val DEAD_ZONE = 0.32f

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun mixHue(a: Float, b: Float, t: Float): Float {
        if (t <= 0f) return a
        val ra = Math.toRadians(a.toDouble()); val rb = Math.toRadians(b.toDouble())
        val x = cos(ra) * (1 - t) + cos(rb) * t; val y = sin(ra) * (1 - t) + sin(rb) * t
        return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
    }

    /** Ground from a strip of luminance samples (robust: 12th and 88th percentiles). */
    fun ground(samples: FloatArray, n: Int = samples.size, hue: Float = 0f, chroma: Float = 0f, busy: Float = 0f): Ground {
        if (n <= 0) return Ground(0.5f, 0.5f, 0.5f, hue, chroma, busy)
        val s = samples.copyOf(n).also { it.sort() }
        var sum = 0f; for (v in s) sum += v
        return Ground(s[(n * 0.12f).toInt().coerceAtMost(n - 1)], sum / n, s[min(n - 1, max(0, (n * 0.88f).toInt()))], hue, chroma, busy)
    }
}
