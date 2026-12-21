package app.atmos.core.color

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Local perceived brightness, detail and chromaticity. Averaging a/b avoids jumps at hue wrap. */
internal data class IconPatch(val light: Float, val detail: Float, val a: Float, val b: Float)

/** Small, immutable field shared by every icon on a wallpaper. No bitmap reads while scrolling. */
internal class IconField(
    private val cols: Int, private val rows: Int,
    private val light: FloatArray,
    private val detail: FloatArray? = null,
    chroma: FloatArray? = null, hue: FloatArray? = null,
) {
    private val a = if (chroma == null || hue == null) null else FloatArray(light.size) {
        chroma[it] * cos(Math.toRadians(hue[it].toDouble())).toFloat()
    }
    private val b = if (chroma == null || hue == null) null else FloatArray(light.size) {
        chroma[it] * sin(Math.toRadians(hue[it].toDouble())).toFloat()
    }

    /** Screen fractions. A tent kernel gives cells zero weight as they enter or leave the footprint. */
    fun sample(centerX: Float, centerY: Float, width: Float, height: Float): IconPatch {
        val x = centerX.coerceIn(0f, 1f) * cols - 0.5f
        val y = centerY.coerceIn(0f, 1f) * rows - 0.5f
        val rx = max(1.35f, 0.9f * width * cols)
        val ry = max(1.35f, 0.9f * height * rows)
        var weight = 0f
        var mean = 0f
        var square = 0f
        var texture = 0f
        var ax = 0f
        var by = 0f
        for (j in max(0, (y - ry).toInt())..min(rows - 1, (y + ry).toInt())) {
            val wy = (1f - kotlin.math.abs(y - j) / ry).coerceAtLeast(0f)
            for (i in max(0, (x - rx).toInt())..min(cols - 1, (x + rx).toInt())) {
                val w = wy * (1f - kotlin.math.abs(x - i) / rx).coerceAtLeast(0f)
                val k = j * cols + i
                val v = light[k]
                weight += w
                mean += w * v
                square += w * v * v
                texture += w * (detail?.get(k) ?: 0f)
                ax += w * (a?.get(k) ?: 0f)
                by += w * (b?.get(k) ?: 0f)
            }
        }
        mean /= weight
        // Variance stays smooth when a new edge has only a fraction of a pixel of weight.
        val variance = (square / weight - mean * mean).coerceAtLeast(0f)
        return IconPatch(mean, (texture / weight + variance * 2.8f).coerceIn(0f, 1f), ax / weight, by / weight)
    }
}

/** All layers use the same reading. Scrolling never reverses foreground and backing polarity. */
internal data class IconTone(val ink: Color, val glow: Color, val support: Float, val tint: Float)

internal class IconContrast(accent: Color, private val lightSurface: Boolean) {
    private val lab = accent.convert(ColorSpaces.Oklab)
    fun resolve(patch: IconPatch): IconTone {
        val difficulty = (if (lightSurface) 1f - patch.light else patch.light).coerceIn(0f, 1f)
        val t = difficulty * difficulty * (3f - 2f * difficulty)
        val support = (t + (1f - t) * 0.65f * patch.detail).coerceIn(0f, 1f)
        val l = if (lightSurface) 0.445f - 0.255f * support else 0.765f + 0.209f * support
        val local = (sqrt(patch.a * patch.a + patch.b * patch.b) * 5f).coerceAtMost(0.6f)
        val a = lab.green * (1f - local) + patch.a * local
        val b = lab.blue * (1f - local) + patch.b * local
        val chroma = sqrt(a * a + b * b).coerceAtLeast(0.001f)
        fun color(value: Float, limit: Float): Color {
            val scale = min(1f, limit / chroma)
            return Color(value, a * scale, b * scale, colorSpace = ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
        }
        val ink = color(l, 0.09f - 0.065f * support)
        return IconTone(ink, color(0.78f, 0.14f), support, 0.69f * support)
    }
}
