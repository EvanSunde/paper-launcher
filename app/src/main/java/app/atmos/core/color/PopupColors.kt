package app.atmos.core.color

import androidx.compose.ui.graphics.Color
import app.atmos.data.SurfaceTone

internal data class PopupColors(val palette: AtmosPalette, val labelBacking: Color, val danger: Color)

/**
 * Keep the original full-field glass. If the worst part of the frozen sample still fails
 * contrast, back the labels rather than masking the entire menu.
 */
internal fun popupColors(source: AtmosPalette, tone: SurfaceTone, samples: List<Color>, density: Float): PopupColors {
    fun forTone(light: Boolean): Pair<PopupColors, Float> {
        val glass = if (source.isLight == light) source
            else AtmosPalette.build(source.accent, source.accentAlt, source.glow, light)
        val ink = if (light) Color(0xFF14151B) else Color(0xFFF9FAFF)
        val backing = if (light) Color(0xFFF7F5FA) else Color(0xFF16151D)
        val local = samples.ifEmpty { if (light) listOf(Color(0xFFC4C2CA)) else listOf(Color(0xFF3D3A48)) }
        val coat = glass.glassTint.copy(alpha = (glass.glassTint.alpha * 1.7f * 0.62f).coerceIn(0f, 1f))
        val rendered = local.map { Contrast.over(coat, it) }
        var opacity = density.coerceIn(0f, 1f) * if (samples.isEmpty()) 0.27f else 0.09f
        fun worst() = rendered.minOf { Contrast.ratio(ink, Contrast.over(backing.copy(alpha = opacity), it)) }
        while (worst() < 4.9 && opacity < 0.86f) opacity = (opacity + 0.04f).coerceAtMost(0.86f)
        val danger = if (light) Color(0xFF79222A) else Color(0xFFFFC3C8)
        return PopupColors(glass.copy(onGlass = ink, onGlassMuted = ink.copy(alpha = 0.91f)), backing.copy(alpha = opacity), danger) to opacity
    }
    return when (tone) {
        SurfaceTone.Light -> forTone(true).first
        SurfaceTone.Dark -> forTone(false).first
        SurfaceTone.Wallpaper -> {
            val suggested = forTone(source.isLight)
            val opposite = forTone(!source.isLight)
            if (opposite.second + 0.09f < suggested.second) opposite.first else suggested.first
        }
    }
}
