package app.atmos.core.color

import androidx.compose.ui.graphics.Color

internal data class EditorGlass(val palette: AtmosPalette, val support: Color)

/** Contrast for control trays only; never shade the wallpaper preview outside the editor. */
internal fun editorGlass(source: AtmosPalette, emphasis: Float): EditorGlass {
    val light = source.isLight
    val ink = if (light) Color(0xFF181820) else Color(0xFFFAFAFF)
    val hue = OkLch.from(source.accent)
    val base = OkLch(if (light) 0.97 else 0.19, hue.c.coerceAtMost(0.045), hue.h).toColor()
    val accent = OkLch(if (light) 0.44 else 0.76, hue.c.coerceIn(0.04, 0.15), hue.h).toColor()
    val photoExtreme = if (light) Color.Black else Color.White
    val coat = source.glassTint.copy(alpha = (source.glassTint.alpha * emphasis * 0.62f).coerceIn(0f, 1f))
    // Include the sheen and the selected/Done chip so small captions remain legible everywhere.
    val bare = Contrast.over(coat, photoExtreme)
    val scene = if (light) bare else Contrast.over(Color.White.copy(alpha = 0.10f * emphasis), bare)
    var density = 0.14f
    fun selected(): Color = Contrast.over(accent.copy(alpha = 0.32f), Contrast.over(base.copy(alpha = density), scene))
    while (Contrast.ratio(ink, selected()) < 5.25 && density < 0.92f)
        density = (density + 0.035f).coerceAtMost(0.92f)
    return EditorGlass(
        source.copy(onGlass = ink, onGlassMuted = ink, accent = accent, glassEdge = ink.copy(alpha = 0.30f)),
        base.copy(alpha = density),
    )
}
