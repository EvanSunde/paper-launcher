package app.atmos.core.color

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.atmos.wallpaper.SceneProfile
import kotlin.math.floor

data class SceneLightSample(val tint: Color, val luma: Float, val detail: Float, val light: Float)

internal fun sceneGlassTint(base: Color, local: SceneLightSample, guarded: Boolean = false): Color {
    // Borrow hue while keeping the glass's light/dark decision and text polarity intact.
    val from = OkLch.from(base)
    val to = OkLch.from(local.tint)
    val mix = if (guarded) 0.24 else 0.62
    val hueDelta = ((to.h - from.h + 540.0) % 360.0) - 180.0
    val chroma = (from.c + (to.c - from.c) * mix).coerceAtMost(if (guarded) 0.062 else 0.11)
    val hue = if (from.c < 0.022) to.h else (from.h + hueDelta * mix + 360.0) % 360.0
    return OkLch(from.l, chroma, hue).toColor(alpha = base.alpha)
}

/** One small, continuous wallpaper field, shared by clock-adjacent materials and icons.
 * No image reads, ML, or disk work are needed when sampling this field during touch or scrolling.
 */
class SceneLightMap private constructor(
    private val cols: Int, private val rows: Int, private val colors: IntArray,
    private val details: FloatArray, private val screenLight: Float,
) {
    fun sample(u: Float, v: Float): SceneLightSample {
        val x = unit(u) * (cols - 1)
        val y = unit(v) * (rows - 1)
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val x1 = (x0 + 1).coerceAtMost(cols - 1)
        val y1 = (y0 + 1).coerceAtMost(rows - 1)
        val ax = x - x0
        val ay = y - y0
        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        fun color(cx: Int, cy: Int) = Color(colors[cy * cols + cx])
        val left = lerp(color(x0, y0), color(x0, y1), ay)
        val right = lerp(color(x1, y0), color(x1, y1), ay)
        val tint = lerp(left, right, ax)
        val detail = mix(mix(details[y0 * cols + x0], details[y0 * cols + x1], ax),
            mix(details[y1 * cols + x0], details[y1 * cols + x1], ax), ay)
        val dx = luma(color((x1 + 1).coerceAtMost(cols - 1), y0)) - luma(color((x0 - 1).coerceAtLeast(0), y0))
        return SceneLightSample(tint, luma(tint), detail, (screenLight * 0.55f + dx * 0.9f).coerceIn(-1f, 1f))
    }

    companion object {
        private fun unit(n: Float) = n.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f
        private fun luma(c: Color) = c.red * 0.2126f + c.green * 0.7152f + c.blue * 0.0722f

        internal fun fromGrid(cols: Int, rows: Int, colors: IntArray, detail: FloatArray, light: Float): SceneLightMap {
            require(cols > 1 && rows > 1 && colors.size == cols * rows && detail.size == colors.size)
            return SceneLightMap(cols, rows, colors.copyOf(), FloatArray(detail.size) { unit(detail[it]) },
                light.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f)
        }

        internal fun fromWallpaper(frost: Bitmap, profile: SceneProfile): SceneLightMap {
            val cols = SceneProfile.COLS
            val rows = SceneProfile.ROWS
            val rgb = IntArray(cols * rows) { i ->
                val u = ((i % cols + 0.5f) / cols * frost.width).toInt().coerceIn(0, frost.width - 1)
                val v = ((i / cols + 0.5f) / rows * frost.height).toInt().coerceIn(0, frost.height - 1)
                frost.getPixel(u, v)
            }
            val detail = FloatArray(rgb.size) { i -> profile.busyness.getOrElse(i) { 0.2f } }
            return fromGrid(cols, rows, rgb, detail, profile.lightSide)
        }
    }
}
