package app.atmos.core.color

import androidx.compose.ui.graphics.Color
import app.atmos.data.SurfaceTone

internal const val POPUP_BACKDROP_CHROMA = 0.28f

/** Matches the glass backdrop filter: keep luminance detail but let the scene palette set hue. */
internal fun popupBackdropColor(color: Color): Color {
    val luma = color.red * 0.213f + color.green * 0.715f + color.blue * 0.072f
    val s = POPUP_BACKDROP_CHROMA
    return Color(luma + (color.red - luma) * s, luma + (color.green - luma) * s, luma + (color.blue - luma) * s)
}

internal data class PopupColors(val palette: AtmosPalette, val labelBacking: Color, val danger: Color)

/**
 * One material per wallpaper, independent of where the menu was opened. The image still
 * shows through the glass; any extra contrast support sits underneath labels only.
 */
internal fun popupColors(source: AtmosPalette, tone: SurfaceTone, samples: List<Color>, density: Float): PopupColors {
    fun forTone(light: Boolean): PopupColors {
        val glass = if (source.isLight == light) source
            else AtmosPalette.build(source.accent, source.accentAlt, source.glow, light)
        val ink = if (light) Color(0xFF14151B) else Color(0xFFF9FAFF)
        val backing = if (light) Color(0xFFF7F5FA) else Color(0xFF16151D)
        val local = samples.ifEmpty { if (light) listOf(Color(0xFFC4C2CA)) else listOf(Color(0xFF3D3A48)) }
        val coat = glass.glassTint.copy(alpha = (glass.glassTint.alpha * 1.7f * 0.62f).coerceIn(0f, 1f))
        val rendered = local.map { Contrast.over(coat, popupBackdropColor(it)) }
        var opacity = density.coerceIn(0f, 1f) * if (samples.isEmpty()) 0.27f else 0.09f
        fun worst() = rendered.minOf { Contrast.ratio(ink, Contrast.over(backing.copy(alpha = opacity), it)) }
        while (worst() < 4.9 && opacity < 0.86f) opacity = (opacity + 0.04f).coerceAtMost(0.86f)
        val danger = if (light) Color(0xFF79222A) else Color(0xFFFFC3C8)
        return PopupColors(glass.copy(onGlass = ink, onGlassMuted = ink.copy(alpha = 0.91f)), backing.copy(alpha = opacity), danger)
    }
    return when (tone) {
        SurfaceTone.Light -> forTone(true)
        SurfaceTone.Dark -> forTone(false)
        SurfaceTone.Wallpaper -> forTone(source.isLight)
    }
}
