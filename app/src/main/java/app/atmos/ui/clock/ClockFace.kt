package app.atmos.ui.clock

import app.atmos.data.ClockMode
import app.atmos.wallpaper.SceneProfile

/**
 * How the clock is made, as if it were part of the photo. "Auto" picks one from what the scene shows:
 * water bends the wallpaper through the digits, inclined surfaces can receive a perspective wrap,
 * and an open sky can get soft floating digits.
 *
 * The mode (Subtle / Balanced / Expressive) still sets the size and the line layout.
 */
enum class ClockFace(val label: String, val blurb: String) {
    Poster("Poster", "Tall solid digits; the subject steps in front"),
    Monolith("Monolith", "Carved 3D blocks that turn as you tilt"),
    Glass("Liquid glass", "Digits bend light from the wallpaper"),
    Cloud("Cloud", "Soft digits floating in the sky"),
    Water("Submerged", "Moving refraction and reflections below the waterline"),
    Lane("Perspective", "Wraps the time around the scene’s perspective"),
    Board("Flip board", "Split-flap tiles lined up like a departures board"),
    Neon("Neon", "Glowing tubes for night scenes"),
    Outline("Outline", "Fine lines the subject cuts through"),
    Window("Cutout", "The wallpaper dims; the digits show it at full brightness");

    internal val supportsSplit: Boolean get() = this != Water && this != Lane && this != Board

    /** Font for this face in [mode]. */
    fun font(mode: ClockMode): FontSpec = when (this) {
        Poster -> when (mode) {
            ClockMode.Subtle -> FontSpec(340, 100f)
            ClockMode.Balanced -> FontSpec(560, 70f, figureHeight = 788)
            ClockMode.Expressive -> FontSpec(860, 42f, figureHeight = 788)
        }
        Monolith -> FontSpec(if (mode == ClockMode.Subtle) 760 else 920, if (mode == ClockMode.Expressive) 62f else 82f, figureHeight = 760)
        Glass -> FontSpec(if (mode == ClockMode.Subtle) 600 else 800, if (mode == ClockMode.Expressive) 70f else 100f, figureHeight = 760)
        Cloud -> FontSpec(if (mode == ClockMode.Subtle) 560 else 700, 120f, grade = 40, figureHeight = 700)
        Water -> FontSpec(if (mode == ClockMode.Subtle) 600 else 760, if (mode == ClockMode.Expressive) 66f else 96f, figureHeight = 760)
        Lane -> FontSpec(780, 30f, figureHeight = 788)
        Board -> FontSpec(640, 92f, figureHeight = 720)
        Neon -> FontSpec(320, if (mode == ClockMode.Expressive) 60f else 90f, figureHeight = 760)
        Outline -> FontSpec(if (mode == ClockMode.Subtle) 200 else 260, if (mode == ClockMode.Expressive) 50f else 85f, figureHeight = 788)
        Window -> FontSpec(if (mode == ClockMode.Subtle) 800 else 1000, if (mode == ClockMode.Expressive) 60f else 90f, figureHeight = 788)
    }

    /** Glyph size in sp, before the user's scale. */
    fun sizeSp(mode: ClockMode): Float {
        val base = when (mode) { ClockMode.Subtle -> 64f; ClockMode.Balanced -> 108f; ClockMode.Expressive -> 176f }
        return when (this) {
            Lane -> base * 1.05f // compensate for mild foreshortening
            Board -> base * 0.78f // tiles add their own frame
            Cloud -> base * 0.95f
            Window -> base * 1.08f
            else -> base
        }
    }

    /** Hours above minutes (poster stack) or one line. */
    fun stacked(mode: ClockMode) = mode == ClockMode.Expressive && this != Lane

    companion object {
        fun parse(name: String?): ClockFace? = entries.firstOrNull { it.name == name }

        /** The face that fits this scene best. */
        fun auto(p: SceneProfile?, mode: ClockMode): ClockFace {
            val labels = p?.labels.orEmpty().map { it.first.lowercase() }
            fun any(vararg k: String) = labels.any { l -> k.any { l.contains(it) } }
            val dark = (p?.meanBrightness ?: 0.5f) < 0.2f
            return when {
                any("underwater", "sea", "ocean", "lake", "river", "waterfall", "swimming", "surfing", "pool", "aquarium", "coral", "reef", "wave", "beach") -> Water
                any("road", "track", "runway", "highway", "street", "asphalt", "racing", "race", "stadium", "running", "railway", "rail", "crosswalk", "parking") -> Lane
                any("airplane", "aircraft", "aviation", "airport", "train", "bus", "car", "vehicle", "motorcycle", "bicycle", "sport", "team", "jersey") -> Board
                dark && any("night", "neon", "concert", "fireworks", "nightlife", "city", "light", "star") -> Neon
                any("mountain", "rock", "cliff", "glacier", "iceberg", "desert", "canyon", "hill", "volcano", "building", "skyscraper", "architecture", "tower", "monument", "statue") -> Monolith
                any("sky", "cloud", "sunset", "sunrise", "dusk", "dawn", "horizon", "rainbow") && (p?.subjectCoverage ?: 0f) < 0.12f -> Cloud
                any("person", "smile", "selfie", "hair", "face", "beard", "fashion", "dog", "cat", "pet", "bird", "flower", "plant") -> Poster
                dark -> Glass
                (p?.meanBusyness ?: 0f) > 0.33f -> Outline
                mode == ClockMode.Subtle -> Glass
                else -> Poster
            }
        }
    }
}
