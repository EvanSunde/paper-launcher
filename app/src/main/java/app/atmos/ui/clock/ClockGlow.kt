package app.atmos.ui.clock

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.atmos.core.color.OkLch
import app.atmos.wallpaper.SceneAnalyzer
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Vibrancy and glow for the glass and water clock faces.
 *
 * Vibrancy lifts the colours seen through the digits (saturation around their own luminance, a little
 * contrast about the scene's mean and a shadow-weighted brightness lift) so the glass separates from the
 * photo instead of reading as a grey copy of it. It adapts to the tone behind the clock: dark photos are
 * lifted more, bright ones mostly gain colour and keep their highlights.
 *
 * Glow is light the glass catches and gives off: a thin specular edge on the lit side, a soft inner light
 * along the contour and a bloom around the digits in a vivid tone from the wallpaper. Every mask it needs
 * is made once per digit atlas, so a frame only tints and places bitmaps.
 */

/** Colour treatment of what is seen through the glass. [IDENTITY] leaves every pixel unchanged. */
internal data class ClockVibrancy(val saturation: Float, val contrast: Float, val pivot: Float, val lift: Float) {
    val identity: Boolean get() = saturation == 1f && contrast == 1f && lift == 0f

    /**
     * The same treatment as one colour matrix, for the paths without a runtime shader. Saturation keeps
     * luminance; the lift is weighted by (1 - luminance), which is linear in RGB, so it fits a matrix too.
     * [extraSaturation] folds in the glass density's own saturation (the operations commute).
     */
    fun matrix(extraSaturation: Float = 1f): ColorMatrix {
        val s = saturation * extraSaturation
        val wr = 0.2126f; val wg = 0.7152f; val wb = 0.0722f
        val c = contrast
        val offset = (pivot * (1f - c) + lift) * 255f
        fun row(own: Int): FloatArray {
            val m = FloatArray(5)
            val lum = floatArrayOf(wr, wg, wb)
            for (i in 0..2) m[i] = c * ((1f - s) * lum[i] + if (i == own) s else 0f) - lift * lum[i]
            m[4] = offset
            return m
        }
        return ColorMatrix(row(0) + row(1) + row(2) + floatArrayOf(0f, 0f, 0f, 1f, 0f))
    }

    companion object {
        val IDENTITY = ClockVibrancy(1f, 1f, 0.5f, 0f)
    }
}

/**
 * Vibrancy for [amount] (0 = off, exactly the old look) over a backdrop of mean luminance [luma].
 * Dark photos: more saturation and a stronger lift. Bright photos: less contrast and lift, so
 * highlights do not clip (the shader also protects them per pixel).
 */
internal fun clockVibrancy(amount: Float, luma: Float): ClockVibrancy {
    val v = amount.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
    if (v == 0f) return ClockVibrancy.IDENTITY
    val l = luma.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.5f
    val dark = 1f - l
    return ClockVibrancy(
        saturation = 1f + v * (0.62f + 0.48f * dark),
        contrast = 1f + v * (0.30f - 0.20f * l),
        pivot = l.coerceIn(0.18f, 0.72f),
        lift = v * (0.03f + 0.24f * dark * dark),
    )
}

/**
 * The glow's colour: the most vivid tone behind the clock (or [fallback] on a neutral photo), made
 * light and clearly coloured, as light passing through tinted glass.
 */
internal fun clockGlowTint(tone: ClockTone?, fallback: Color, mix: Color? = null): Color {
    val colourful = tone == null || tone.chroma > 0.045f
    val base = if (tone != null && colourful) tone.vivid else fallback
    val picked = if (mix != null) androidx.compose.ui.graphics.lerp(base, mix, 0.45f) else base
    val lch = OkLch.from(picked)
    // A neutral photo keeps a nearly white light rather than taking on a colour it does not have.
    val chroma = if (colourful) (lch.c * 1.45).coerceIn(0.05, 0.16) else (lch.c * 0.6).coerceAtMost(0.035)
    return OkLch(0.86, chroma, lch.h).toColor()
}

/** Bloom strength for [glow] over a backdrop of luminance [luma]: a light halo reads less on a bright photo. */
internal fun clockBloom(glow: Float, luma: Float): Float {
    val g = glow.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
    val l = luma.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.5f
    return g * (1.05f - 0.45f * l)
}

/**
 * Extra masks for the glow, made once per [DigitAtlas] off the main thread:
 * - [bloom]: each character blurred wide (about 9% of the type size) with room to spread, drawn scaled.
 * - [inner]: the fill times one minus its blur: bright just inside the contour, dark in the strokes' core.
 */
internal class GlowAtlas(val bloom: Map<Char, Glyph>, val inner: Map<Char, Glyph>, val bloomScale: Float) {
    private val shaders = HashMap<Char, android.graphics.BitmapShader>()

    /** The bloom mask as a smoothly filtered shader, for the caustics (made once per character). */
    @androidx.annotation.RequiresApi(33)
    fun bloomShader(ch: Char): android.graphics.BitmapShader? {
        val glyph = bloom[ch] ?: return null
        return shaders.getOrPut(ch) {
            android.graphics.BitmapShader(glyph.image.asAndroidBitmap(),
                android.graphics.Shader.TileMode.DECAL, android.graphics.Shader.TileMode.DECAL)
                .apply { filterMode = android.graphics.BitmapShader.FILTER_MODE_LINEAR }
        }
    }

    companion object {
        private val cache = WeakHashMap<DigitAtlas, GlowAtlas>()

        fun trimMemory() = synchronized(cache) { cache.clear() }

        fun cached(a: DigitAtlas): GlowAtlas? = synchronized(cache) { cache[a] }

        fun of(a: DigitAtlas): GlowAtlas {
            cached(a)?.let { return it }
            val bloom = HashMap<Char, Glyph>(); val inner = HashMap<Char, Glyph>()
            val f = (a.size / 40f).coerceAtLeast(1f)
            val pad = (a.size * 0.30f).roundToInt()
            val filter = Paint(Paint.FILTER_BITMAP_FLAG)
            for ((ch, gl) in a.fill) {
                val src = gl.image.asAndroidBitmap()
                val bw = max(1, ((gl.w + 2 * pad) / f).roundToInt()); val bh = max(1, ((gl.h + 2 * pad) / f).roundToInt())
                val small = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                Canvas(small).drawBitmap(src, null, RectF(pad / f, pad / f, (pad + gl.w) / f, (pad + gl.h) / f), filter)
                bloom[ch] = Glyph(SceneAnalyzer.boxBlur(small, radius = 3, passes = 3).asImageBitmap(),
                    gl.dx - pad, gl.dy - pad, gl.w + 2 * pad, gl.h + 2 * pad, gl.advance)
                small.recycle()

                val soft = a.soft[ch] ?: continue
                val sb = soft.image.asAndroidBitmap()
                val qw = sb.width; val qh = sb.height
                val q = Bitmap.createBitmap(qw, qh, Bitmap.Config.ARGB_8888)
                Canvas(q).drawBitmap(src, null, RectF(0f, 0f, qw.toFloat(), qh.toFloat()), filter)
                val fill = IntArray(qw * qh).also { q.getPixels(it, 0, qw, 0, 0, qw, qh) }
                val blur = IntArray(qw * qh).also { sb.getPixels(it, 0, qw, 0, 0, qw, qh) }
                q.recycle()
                for (i in fill.indices) {
                    val fa = (fill[i] ushr 24) / 255f
                    val ba = (blur[i] ushr 24) / 255f
                    val v = (fa * (1f - ba) * 2.4f).coerceIn(0f, 1f)
                    fill[i] = (v * 255f).roundToInt() shl 24
                }
                inner[ch] = Glyph(Bitmap.createBitmap(fill, qw, qh, Bitmap.Config.ARGB_8888).asImageBitmap(),
                    gl.dx, gl.dy, gl.w, gl.h, gl.advance)
            }
            return GlowAtlas(bloom, inner, f).also { synchronized(cache) { cache[a] = it } }
        }
    }
}

/**
 * Shared AGSL: vibrancy for a colour seen through the glass or water. Positive changes fade out toward
 * white so highlights never clip; with saturation = contrast = 1 and lift = 0 it returns [c] unchanged.
 */
internal const val VIBRANCY_AGSL = """
uniform float vibSaturation;
uniform float vibContrast;
uniform float vibPivot;
uniform float vibLift;
float3 vivid(float3 c) {
    float l = dot(c, float3(0.2126, 0.7152, 0.0722));
    float3 v = mix(float3(l), c, vibSaturation);
    v = (v - vibPivot) * vibContrast + vibPivot + vibLift * (1.0 - l);
    float3 d = v - c;
    float hi = max(max(c.r, c.g), c.b);
    d = max(d, float3(0.0)) * (1.0 - 0.85 * smoothstep(0.62, 1.0, hi)) + min(d, float3(0.0)) * (0.4 + 0.6 * smoothstep(0.0, 0.12, l));
    return clamp(c + d, 0.0, 1.0);
}
"""

/**
 * Light from the water's surface, focused into a moving net of caustics that spills just around the
 * submerged digits. [mask] is the glyph's bloom (a wide blur), so the light fades with distance.
 */
internal const val CAUSTIC_AGSL = """
uniform shader mask;
uniform float2 maskOrigin;
uniform float maskScale;
uniform float phase;
uniform float cell;
uniform float level;
uniform float band;
uniform float3 tint;
uniform float amount;
half4 main(float2 p) {
    float under = smoothstep(level - band * 0.25, level + band, p.y);
    if (under <= 0.0) { return half4(0.0); }
    float m = float(mask.eval((p - maskOrigin) / maskScale).a);
    if (m < 0.02) { return half4(0.0); }
    // A classic tileable caustic: three warped passes, sharpened into bright filaments.
    float2 uv = mod(p / cell * 6.2831853, 6.2831853) - 250.0;
    float2 i = uv;
    float c = 0.6;
    for (int n = 0; n < 3; n++) {
        float t = phase * (1.0 - 3.5 / float(n + 1));
        i = uv + float2(cos(t - i.x) + sin(t + i.y), sin(t - i.y) + cos(t + i.x));
        c += 1.0 / length(float2(uv.x / (sin(i.x + t) / 0.005), uv.y / (cos(i.y + t) / 0.005)));
    }
    c /= 3.0;
    c = 1.17 - pow(c, 1.4);
    float light = clamp(pow(abs(c), 8.0), 0.0, 1.0) * 0.8;
    float k = clamp(light * m * 1.6, 0.0, 1.0) * under * amount;
    return half4(half3(tint * k), half(k));
}
"""
