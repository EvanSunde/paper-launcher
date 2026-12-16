package app.atmos.core.color

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import app.atmos.data.SurfaceTone

/** Resolve the material and its ink together, against the worst possible local backdrop. */
internal data class SurfaceColors(val palette: AtmosPalette, val veil: Color, val danger: Color)

internal fun surfaceColors(source: AtmosPalette, tone: SurfaceTone, strength: Float): SurfaceColors {
    val light = when (tone) {
        SurfaceTone.Wallpaper -> source.isLight
        SurfaceTone.Light -> true
        SurfaceTone.Dark -> false
    }
    val hue = OkLch.from(source.accent)
    // Borrow the actual accent hue without producing neon text or muddy glass.
    val base = OkLch(if (light) 0.965 else 0.22, minOf(hue.c * 0.46, 0.052), hue.h).toColor()
    val ink = if (light) Color(0xFF171820) else Color(0xFFFAFBFF)
    val muted = if (light) Color(0xFF363A43) else Color(0xFFE3E8F1)
    val alpha = 0.76f + strength.coerceIn(0f, 1f) * 0.23f
    // A bounded backing protects type across flash-white and black patches, not just an average pixel.
    val extreme = if (light) Color.Black else Color.White
    val highlightExtreme = lerp(Contrast.over(base.copy(alpha = alpha), extreme), extreme, 0.16f)
    val surface = Contrast.over(base.copy(alpha = alpha), extreme)
    val contrastBound = if (light) {
        if (highlightExtreme.luminance() < surface.luminance()) highlightExtreme else surface
    } else {
        if (highlightExtreme.luminance() > surface.luminance()) highlightExtreme else surface
    }
    fun safe(tint: Color) = Contrast.ensure(OkLch.from(tint), contrastBound, 5.0).toColor()
    return SurfaceColors(
        source.copy(
            isLight = light,
            glassTint = lerp(base, ink, 0.08f).copy(alpha = 0.38f),
            onGlass = ink,
            onGlassMuted = safe(muted),
            accent = safe(source.accent),
            accentAlt = safe(source.accentAlt),
            glassEdge = ink.copy(alpha = if (light) 0.18f else 0.23f),
        ),
        veil = base.copy(alpha = alpha),
        danger = safe(if (light) Color(0xFF9B252E) else Color(0xFFFFAAB0)),
    )
}
