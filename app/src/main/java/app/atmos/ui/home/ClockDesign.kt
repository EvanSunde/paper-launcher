package app.atmos.ui.home

import app.atmos.data.ClockMode
import app.atmos.ui.clock.ClockArrangement
import app.atmos.ui.clock.ClockFace
import app.atmos.wallpaper.SceneConcepts
import app.atmos.wallpaper.SceneSemantics
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Where on screen a composed clock lives and how it relates to the picture. A layout steers the planner's
 * search toward its zone; the planner still checks legibility everywhere.
 */
enum class ClockComposeLayout(
    val label: String, val zoneY: Float?, val arrangement: ClockArrangement?,
    val scale: ClosedFloatingPointRange<Float>, val split: Boolean?, val sided: Boolean = false,
) {
    Crown("Across the top", 0.14f, ClockArrangement.Line, 1.0f..1.25f, false),
    Corner("In a corner", 0.13f, ClockArrangement.Stacked, 0.78f..0.98f, false, sided = true),
    Column("Down the side", 0.30f, ClockArrangement.Stacked, 1.12f..1.40f, false, sided = true),
    Middle("Through the middle", 0.40f, ClockArrangement.Line, 1.0f..1.30f, false),
    Low("Low and quiet", 0.58f, ClockArrangement.Line, 0.82f..1.02f, false),
    Around("Around the subject", null, null, 1.0f..1.28f, true),
}

/**
 * A design brief for one wallpaper, every value continuous: what the type should be like and where it
 * should go, read from everything Paper knows about the photo. All 44 scene concepts (when the image
 * model has read the photo) and the photo's own measurements (always) contribute; nothing here is a
 * template, the generator samples around these targets.
 */
data class DesignIntent(
    /** -1 hairline .. 1 heavy. */ val weight: Float,
    /** -1 condensed .. 1 wide. */ val width: Float,
    /** -1 small .. 1 monumental. */ val scale: Float,
    /** 0 crisp .. 1 soft (shadow, outline, gradient). */ val softness: Float,
    /** 0 .. 1 luminous treatments (neon, glow-friendly materials). */ val glow: Float,
    /** 0 opaque .. 1 see-through (glass, water, lower opacity). */ val translucency: Float,
    /** -1 cool .. 1 warm (how much of the scene's colour the type carries). */ val warmth: Float,
    /** -1 tight .. 1 airy letter spacing. */ val tracking: Float,
    /** 0 .. 1: how far from the safe answer the exploration may go. */ val adventure: Float,
    val layouts: Map<ClockComposeLayout, Float>,
    val materials: Map<ClockFace, Float>,
    /** The order Regenerate explores in, for this kind of picture. */
    val axes: List<ExploreAxis>,
) {
    companion object {
        fun of(t: SceneTraits, sem: SceneSemantics?, mode: ClockMode, autoFace: ClockFace): DesignIntent {
            fun s(id: String) = sem?.score(id) ?: 0f
            fun any(vararg k: String) = t.labels.any { l -> k.any { l.contains(it) } }
            // Measurements stand in for concepts when the image model hasn't read the photo.
            val photographic = s(SceneConcepts.PHOTO)
            val pet = s(SceneConcepts.ANIMAL)
            val floral = s(SceneConcepts.FLOWERS)
            val vehicle = s(SceneConcepts.CAR)
            val mono = s(SceneConcepts.MONOCHROME)
            val upright = ((t.lines.vertical - 0.10f) * 4f).coerceIn(0f, 1f)
            val horizontal = ((t.lines.level - 0.18f) * 2.5f).coerceIn(0f, 1f)
            val detail = ((t.texture - 0.08f) * 5f).coerceIn(0f, 1f)
            val vivid = ((t.colorfulness - 0.025f) * 12f).coerceIn(0f, 1f)
            val dark = max(s(SceneConcepts.DARK), ((0.12f - t.brightness) / 0.12f).coerceIn(0f, 1f))
            val bright = max(s(SceneConcepts.BRIGHT), ((t.brightness - 0.35f) / 0.3f).coerceIn(0f, 1f))
            val calm = max(s(SceneConcepts.CALM), ((0.14f - t.texture) / 0.14f).coerceIn(0f, 1f) * t.empty)
            val mountain = max(s(SceneConcepts.MOUNTAIN), if (any("mountain", "cliff", "hill", "glacier", "volcano")) 0.8f else 0f)
            val portrait = max(max(s(SceneConcepts.PORTRAIT), pet * 0.85f), if (any("person", "face", "selfie", "woman", "man", "girl", "boy")) 0.8f else 0f)
            val city = max(max(s(SceneConcepts.CITY), s(SceneConcepts.ARCHITECTURE)), if (any("building", "city", "skyscraper", "tower")) 0.8f else 0f)
            val water = max(max(s(SceneConcepts.OCEAN), s(SceneConcepts.WATER)), max(s(SceneConcepts.BEACH), if (any("sea", "ocean", "lake", "beach", "water")) 0.7f else 0f))
            val forest = max(s(SceneConcepts.FOREST), if (any("forest", "tree", "jungle", "woods")) 0.8f else 0f)
            val sky = max(s(SceneConcepts.SKY), t.skyCalm)
            val art = max(max(s(SceneConcepts.ILLUSTRATION), s(SceneConcepts.ANIME)), max(s(SceneConcepts.WATERCOLOR), s(SceneConcepts.PIXEL)))
            val graphic = max(max(s(SceneConcepts.GRAPHIC), s(SceneConcepts.ABSTRACT)), s(SceneConcepts.MINIMAL))
            val soft = 0.35f * floral + avg(s(SceneConcepts.DREAMLIKE), s(SceneConcepts.FOG), s(SceneConcepts.WATERCOLOR), s(SceneConcepts.PASTEL), s(SceneConcepts.ANIME), s(SceneConcepts.COZY))
            val neon = max(max(s(SceneConcepts.NEON), s(SceneConcepts.CYBERPUNK)), if (t.brightness < 0.08f && t.colorfulness > 0.06f) 0.6f else 0f)
            val night = max(s(SceneConcepts.NIGHT), s(SceneConcepts.SPACE))
            val warm = avg(s(SceneConcepts.GOLDEN), s(SceneConcepts.SUNSET), s(SceneConcepts.COZY), s(SceneConcepts.DESERT)) + t.warmth * 0.5f
            val cool = avg(s(SceneConcepts.SNOW), s(SceneConcepts.RAIN), s(SceneConcepts.NIGHT), s(SceneConcepts.OCEAN))
            val cinematic = max(s(SceneConcepts.CINEMATIC), s(SceneConcepts.FILM))
            val moody = avg(s(SceneConcepts.MOODY), s(SceneConcepts.DARK_FANTASY), s(SceneConcepts.RAIN), dark)
            val energetic = max(s(SceneConcepts.ENERGETIC), vehicle * 0.8f)
            val wide = 0.42f * horizontal + avg(s(SceneConcepts.LANDSCAPE), water, s(SceneConcepts.DESERT), sky)
            val subjectSide = t.subjectCenterX >= 0f && abs(t.subjectCenterX - 0.5f) > 0.12f
            val subjectTall = t.subjectHeight > 0.35f

            val weight = (0.32f * detail + 0.22f * mono + 0.9f * mountain + 0.6f * city + 0.5f * energetic + 0.5f * cinematic + 0.4f * moody + 0.3f * graphic -
                0.9f * portrait - 0.7f * soft - 0.5f * art * (1f - graphic) - 0.4f * calm - 0.4f * neon).coerceIn(-1f, 1f)
            val width = (-0.48f * upright + 0.8f * wide + 0.4f * graphic + 0.3f * calm - 0.9f * forest - 0.7f * city - 0.5f * (if (subjectTall) portrait else 0f) -
                0.3f * neon).coerceIn(-1f, 1f)
            val scale = (0.8f * mountain + 0.6f * graphic + 0.5f * cinematic + 0.4f * sky + 0.3f * calm - 0.6f * portrait -
                0.5f * s(SceneConcepts.INTERIOR) - 0.4f * s(SceneConcepts.COZY) + when (mode) { ClockMode.Subtle -> -0.5f; ClockMode.Balanced -> 0f; ClockMode.Expressive -> 0.45f })
                .coerceIn(-1f, 1f)
            val softness = (soft * 1.2f + 0.4f * s(SceneConcepts.FOG) + 0.3f * art - 0.4f * graphic - 0.3f * city).coerceIn(0f, 1f)
            val glow = (neon * 1.1f + 0.6f * night + 0.4f * s(SceneConcepts.GOLDEN) + 0.4f * s(SceneConcepts.SUNSET) + 0.3f * s(SceneConcepts.DREAMLIKE)).coerceIn(0f, 1f)
            val translucency = (0.8f * water + 0.5f * s(SceneConcepts.FOG) + 0.4f * s(SceneConcepts.RAIN) + 0.4f * s(SceneConcepts.DREAMLIKE) +
                0.3f * soft - 0.4f * t.texture * 2f).coerceIn(0f, 1f)
            val tracking = (0.22f * photographic + 0.6f * cinematic + 0.5f * calm + 0.4f * graphic + 0.3f * wide - 0.5f * energetic - 0.3f * city).coerceIn(-1f, 1f)
            val adventure = (0.35f + 0.4f * art + 0.3f * graphic + 0.2f * energetic + when (mode) {
                ClockMode.Subtle -> -0.25f; ClockMode.Balanced -> 0f; ClockMode.Expressive -> 0.3f }).coerceIn(0f, 1f)

            val hasSubject = t.subject > 0.04f
            val layouts = mapOf(
                ClockComposeLayout.Crown to 0.46f + 0.56f * sky + 0.5f * mountain + 0.3f * wide,
                ClockComposeLayout.Corner to 0.5f + 0.5f * calm + 0.4f * portrait + 0.3f * s(SceneConcepts.INTERIOR) + (if (mode == ClockMode.Subtle) 0.6f else 0f),
                ClockComposeLayout.Column to 0.32f + 1.5f * upright + (if (subjectSide || subjectTall) 0.7f else 0f) + 0.6f * city + 0.6f * forest + 0.4f * portrait + 0.3f * art,
                ClockComposeLayout.Middle to 0.42f + 0.85f * horizontal + 0.6f * wide + 0.5f * graphic + 0.3f * cinematic + (if (t.horizon != null) 0.4f else 0f),
                ClockComposeLayout.Low to 0.35f + 0.8f * dark + 0.7f * vehicle + 0.45f * vivid + 0.6f * sky * (1f - t.subject) + 0.4f * graphic + 0.3f * calm - 0.3f * (if (t.balanceY > 0.2f) 1f else 0f),
                ClockComposeLayout.Around to if (hasSubject && t.hasDepth) 0.9f + 0.7f * portrait + 0.6f * min(t.near, t.far) + 0.5f * mountain + 0.4f * forest else if (hasSubject) 0.3f else 0f,
            ).mapValues { it.value.coerceAtLeast(0f) }

            val materials = mapOf(
                ClockFace.Poster to 0.32f + 0.46f * graphic + 0.22f * photographic + 0.25f * detail,
                ClockFace.Monolith to 0.22f + 0.8f * mountain + 0.5f * city + 0.4f * cinematic + 0.3f * moody + 0.65f * detail + 0.32f * mono,
                ClockFace.Outline to 0.22f + 0.6f * calm + 0.5f * night + 0.4f * graphic + 0.3f * portrait + 0.4f * mono,
                ClockFace.Glass to 0.25f + 0.8f * translucency + 0.4f * soft + 0.3f * s(SceneConcepts.SNOW) + 0.52f * abs(t.warmth) + 0.28f * bright,
                ClockFace.Neon to 1.4f * neon + 0.5f * night * dark + 0.65f * dark,
                ClockFace.Water to 1.3f * water + (if (t.horizon != null) 0.56f * horizontal else 0f),
                ClockFace.Cloud to 0.76f * sky * (1f - t.texture * 2f).coerceIn(0f, 1f) + 0.5f * s(SceneConcepts.FOG) + 0.3f * s(SceneConcepts.DREAMLIKE),
                ClockFace.Window to 0.6f * graphic + 0.5f * art + 0.9f * vivid + 0.3f * floral,
            ).toMutableMap()
            // Keep the evidence for this material even when the legacy auto picker agrees.
            materials[autoFace] = (materials[autoFace] ?: 0.32f) + 0.12f

            // What to explore first: a portrait's relationship with its subject, a landscape's composition.
            val axes = when {
                portrait > 0.5f -> listOf(ExploreAxis.Subject, ExploreAxis.Typography, ExploreAxis.Composition, ExploreAxis.Material, ExploreAxis.Experimental)
                art > 0.5f || graphic > 0.5f -> listOf(ExploreAxis.Typography, ExploreAxis.Composition, ExploreAxis.Material, ExploreAxis.Experimental, ExploreAxis.Subject)
                water > 0.5f || night > 0.5f || neon > 0.4f -> listOf(ExploreAxis.Material, ExploreAxis.Composition, ExploreAxis.Typography, ExploreAxis.Subject, ExploreAxis.Experimental)
                else -> listOf(ExploreAxis.Composition, ExploreAxis.Subject, ExploreAxis.Typography, ExploreAxis.Material, ExploreAxis.Experimental)
            }
            return DesignIntent(weight, width, scale, softness, glow, translucency, (warm - cool * 0.6f).coerceIn(-1f, 1f), tracking, adventure,
                layouts, materials, axes)
        }

        private fun avg(vararg v: Float) = min(1f, v.sum() / v.size * 1.6f)
    }
}

/** What a Regenerate step changes first. */
enum class ExploreAxis { Composition, Subject, Typography, Material, Experimental }

/**
 * How different two compositions look, per axis (each 0..1). Weight or width alone is a small typographic
 * difference, not a different design.
 */
object ClockDistance {
    fun composition(a: ClockGenerator.Generated, b: ClockGenerator.Generated): Float {
        val pa = center(a); val pb = center(b)
        val place = min(1f, (abs(pa.first - pb.first) + abs(pa.second - pb.second)) * 2.2f)
        val layout = if (a.style.layout != b.style.layout) 0.5f else 0f
        val split = if ((a.placement.split == null) != (b.placement.split == null)) 0.5f else 0f
        return min(1f, place * 0.7f + layout + split * 0.6f)
    }

    fun subject(a: ClockGenerator.Generated, b: ClockGenerator.Generated): Float =
        min(1f, (if (a.placement.hasOcclusion != b.placement.hasOcclusion) 0.7f else 0f) +
            (if ((a.placement.split == null) != (b.placement.split == null)) 0.5f else 0f) +
            (if (a.style.depth != b.style.depth) 0.2f else 0f))

    fun typography(a: ClockGenerator.Generated, b: ClockGenerator.Generated): Float {
        val s = a.style; val o = b.style
        return min(1f, abs(s.weight - o.weight) / 450f + abs(s.width - o.width) / 55f + (if (s.arrangement != o.arrangement) 0.5f else 0f) +
            abs(s.tracking - o.tracking) * 6f + abs(s.size - o.size) * 0.8f)
    }

    fun material(a: ClockGenerator.Generated, b: ClockGenerator.Generated): Float {
        val s = a.style; val o = b.style
        return min(1f, (if (s.material != o.material) 0.8f else 0f) + abs(s.opacity - o.opacity) * 2f + abs(s.gradient - o.gradient) * 0.8f)
    }

    fun along(axis: ExploreAxis, a: ClockGenerator.Generated, b: ClockGenerator.Generated): Float = when (axis) {
        ExploreAxis.Composition -> composition(a, b)
        ExploreAxis.Subject -> subject(a, b)
        ExploreAxis.Typography -> typography(a, b)
        ExploreAxis.Material -> material(a, b)
        ExploreAxis.Experimental -> total(a, b)
    }

    fun total(a: ClockGenerator.Generated, b: ClockGenerator.Generated): Float =
        (composition(a, b) + subject(a, b) * 0.6f + typography(a, b) + material(a, b)) / 3.6f

    private fun center(g: ClockGenerator.Generated): Pair<Float, Float> =
        g.placement.split?.let { (it.hours.x + it.minutes.x) / 2f to (it.hours.y + it.minutes.y) / 2f } ?: (g.placement.x to g.placement.y)
}
