package app.atmos.core.color

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import app.atmos.data.SurfaceTone

/** Resolve the material and its ink together, against the worst possible local backdrop. */
internal data class SurfaceColors(val palette: AtmosPalette, val veil: Color, val danger: Color)

internal fun surfaceColors(source: AtmosPalette, tone: SurfaceTone, strength: Float): SurfaceColors =
    resolvedSurface(source, tone, 0.76f + strength.coerceIn(0f, 1f) * 0.23f)

internal fun stationSurfaceColors(source: AtmosPalette, tone: SurfaceTone, strength: Float): SurfaceColors =
    resolvedSurface(source, tone, 0.67f + strength.coerceIn(0f, 1f) * 0.17f, fixedInkPolarity = true)

private fun resolvedSurface(source: AtmosPalette, tone: SurfaceTone, alpha: Float, fixedInkPolarity: Boolean = false): SurfaceColors {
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
    // A bounded backing protects type across flash-white and black patches, not just an average pixel.
    val extreme = if (light) Color.Black else Color.White
    val composite = Contrast.over(base.copy(alpha = alpha), extreme)
    val highlightExtreme = if (fixedInkPolarity) {
        if (light) composite else Contrast.over(Color.White.copy(alpha = 0.085f), composite)
    } else lerp(composite, extreme, 0.16f)
    val surface = composite
    val contrastBound = if (light) {
        if (highlightExtreme.luminance() < surface.luminance()) highlightExtreme else surface
    } else {
        if (highlightExtreme.luminance() > surface.luminance()) highlightExtreme else surface
    }
    fun safe(tint: Color): Color {
        if (!fixedInkPolarity) return Contrast.ensure(OkLch.from(tint), contrastBound, 5.0).toColor()
        // A bright patch should strengthen pale ink on a dark card, not flip it to black
        // and make the same label unreadable on every ordinary patch of wallpaper.
        val lch = OkLch.from(tint)
        val start = if (light) lch.l.coerceAtMost(0.48) else lch.l.coerceAtLeast(0.82)
        repeat(30) { step ->
            val candidate = lch.withL(start + step * if (light) -0.02 else 0.02).toColor()
            if (Contrast.ratio(candidate, contrastBound) >= 5.0) return candidate
        }
        return ink
    }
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
