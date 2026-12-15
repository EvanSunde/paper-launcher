package app.atmos.core.color

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Every color token the launcher uses. All of them come from the current wallpaper;
 * nothing in the UI picks a color on its own.
 */
@Immutable
data class AtmosPalette(
    /** True when the wallpaper is bright enough that text on it should be dark. */
    val isLight: Boolean,
    /** Text and line icons drawn straight onto the wallpaper. */
    val onWallpaper: Color,
    val onWallpaperMuted: Color,
    /** Primary accent: clock color, active states, line icon strokes. */
    val accent: Color,
    /** A second accent from the wallpaper's other colors. */
    val accentAlt: Color,
    /** Glow behind icons and live elements. */
    val glow: Color,
    /** Tint laid over glass surfaces (already carries its alpha). */
    val glassTint: Color,
    /** Text and icons on glass. */
    val onGlass: Color,
    val onGlassMuted: Color,
    /** Hairline highlight on glass edges. */
    val glassEdge: Color,
    /** Dim layer behind full-screen glass (drawer, menus). */
    val scrim: Color,
) {
    companion object {
        val Default = build(primary = Color(0xFF4F5D7A), secondary = Color(0xFF7A6A8F), tertiary = Color(0xFF8FA0B8), lightWallpaper = false)

        fun from(colors: WallpaperColors?): AtmosPalette {
            if (colors == null) return Default
            val primary = Color(colors.primaryColor.toArgb())
            val secondary = colors.secondaryColor?.let { Color(it.toArgb()) } ?: primary
            val tertiary = colors.tertiaryColor?.let { Color(it.toArgb()) } ?: secondary
            val light = colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
            return build(primary, secondary, tertiary, light)
        }

        fun build(primary: Color, secondary: Color, tertiary: Color, lightWallpaper: Boolean): AtmosPalette {
            val p = OkLch.from(primary)
            val all = listOf(p, OkLch.from(secondary), OkLch.from(tertiary))
            // A near-grey wallpaper borrows its hue from whichever of its colors is most colorful.
            val vivid = all.maxBy { it.c }
            val hue = if (p.c < 0.03 && vivid.c > p.c) vivid.h else p.h
            val chroma = maxOf(p.c, vivid.c)
            val accentC = chroma.coerceIn(0.035, 0.16)
            val altSource = all.drop(1).maxByOrNull { hueDistance(it.h, hue) * it.c } ?: vivid
            // The wallpaper's own lightness stands in for "what is behind the text" until the scene
            // profile (phase 2) gives a per-region brightness map.
            val backdrop = primary

            return if (lightWallpaper) {
                val glassTint = OkLch(0.97, minOf(chroma, 0.03), hue).toColor(alpha = 0.50f)
                val glassOver = Contrast.over(glassTint, backdrop)
                val ink = Contrast.ensure(OkLch(0.24, minOf(chroma, 0.04), hue), backdrop, 4.5)
                val accent = Contrast.ensure(OkLch(0.45, accentC, hue), backdrop, 3.0)
                AtmosPalette(
                    isLight = true,
                    onWallpaper = ink.toColor(),
                    onWallpaperMuted = ink.toColor(alpha = 0.72f),
                    accent = accent.toColor(),
                    accentAlt = Contrast.ensure(OkLch(0.48, altSource.c.coerceIn(0.035, 0.14), altSource.h), backdrop, 3.0).toColor(),
                    glow = OkLch(0.62, minOf(accentC * 1.3, 0.2), hue).toColor(),
                    glassTint = glassTint,
                    onGlass = Contrast.ensure(OkLch(0.22, minOf(chroma, 0.04), hue), glassOver, 4.5).toColor(),
                    onGlassMuted = Contrast.ensure(OkLch(0.40, minOf(chroma, 0.04), hue), glassOver, 3.0).toColor(),
                    glassEdge = Color.White.copy(alpha = 0.55f),
                    scrim = OkLch(0.92, 0.02, hue).toColor(alpha = 0.35f),
                )
            } else {
                val glassTint = OkLch(0.24, minOf(chroma, 0.05), hue).toColor(alpha = 0.42f)
                val glassOver = Contrast.over(glassTint, backdrop)
                val ink = Contrast.ensure(OkLch(0.97, minOf(chroma, 0.02), hue), backdrop, 4.5)
                val accent = Contrast.ensure(OkLch(0.84, accentC, hue), backdrop, 3.0)
                AtmosPalette(
                    isLight = false,
                    onWallpaper = ink.toColor(),
                    onWallpaperMuted = ink.toColor(alpha = 0.74f),
                    accent = accent.toColor(),
                    accentAlt = Contrast.ensure(OkLch(0.82, altSource.c.coerceIn(0.035, 0.14), altSource.h), backdrop, 3.0).toColor(),
                    glow = OkLch(0.74, minOf(accentC * 1.3, 0.2), hue).toColor(),
                    glassTint = glassTint,
                    onGlass = Contrast.ensure(OkLch(0.97, minOf(chroma, 0.02), hue), glassOver, 4.5).toColor(),
                    onGlassMuted = Contrast.ensure(OkLch(0.80, minOf(chroma, 0.03), hue), glassOver, 3.0).toColor(),
                    glassEdge = Color.White.copy(alpha = 0.22f),
                    scrim = OkLch(0.12, minOf(chroma, 0.03), hue).toColor(alpha = 0.45f),
                )
            }
        }

        private fun hueDistance(a: Double, b: Double): Double {
            val d = kotlin.math.abs(a - b) % 360
            return if (d > 180) 360 - d else d
        }
    }
}

/**
 * Watches the system wallpaper's colors and keeps one palette for the whole app.
 * Phase 2 replaces the source with Atmos's own live wallpaper and its scene profile.
 */
class PaletteEngine(private val context: Context, private val scope: CoroutineScope) {
    private val wallpaperManager = WallpaperManager.getInstance(context)
    private val _palette = MutableStateFlow(AtmosPalette.Default)
    val palette: StateFlow<AtmosPalette> = _palette

    /** Colours from Atmos's own scene, used instead of the system wallpaper's in home-screen-only mode. */
    @Volatile private var override: AtmosPalette? = null

    private val listener = WallpaperManager.OnColorsChangedListener { colors, which ->
        if (which and WallpaperManager.FLAG_SYSTEM != 0 && override == null) _palette.value = AtmosPalette.from(colors)
    }

    /** Home-screen-only mode: follow the scene's colours; null goes back to the system wallpaper's. */
    fun follow(colors: WallpaperColors?) {
        if (colors != null) { val p = AtmosPalette.from(colors); override = p; _palette.value = p; return }
        if (override == null) return
        override = null
        scope.launch(Dispatchers.Default) { _palette.value = AtmosPalette.from(runCatching { wallpaperManager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()) }
    }

    /** Used by screenshot tests and, in phase 2, by Atmos's own wallpaper engine. */
    fun set(p: AtmosPalette) { _palette.value = p }

    fun start() {
        scope.launch(Dispatchers.Default) {
            val colors = runCatching { wallpaperManager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
            _palette.value = AtmosPalette.from(colors)
        }
        wallpaperManager.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper()))
    }
}
