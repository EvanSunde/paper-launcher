package app.atmos.ui.home

import androidx.compose.runtime.Immutable
import app.atmos.data.ClockLayer
import app.atmos.data.ClockMode
import app.atmos.ui.clock.ClockArrangement
import app.atmos.ui.clock.ClockFace
import app.atmos.ui.clock.ClockStyle
import app.atmos.wallpaper.SceneGeometry
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** What the generator reads from one photo. Everything is cheap: it comes from analysis already cached per photo. */
@Immutable
data class SceneTraits(
    /** Subject share of the screen, and where its box sits (fractions; -1 when there is none). */
    val subject: Float, val subjectTop: Float, val subjectCenterX: Float, val subjectHeight: Float,
    /** Share of calm cells: room for type. */
    val empty: Float,
    val brightness: Float,
    /** -1 cool .. 1 warm. */
    val warmth: Float,
    val texture: Float,
    val colorfulness: Float,
    /** Depth distribution from the depth map: share of near and far cells, and their spread; [hasDepth] false without a map. */
    val hasDepth: Boolean, val near: Float, val far: Float,
    val lines: SceneMaps.Lines,
    val balanceX: Float, val balanceY: Float,
    /** Horizon (0..1 from top) and the ground's roll in radians, from the depth geometry or the waterline. */
    val horizon: Float?, val roll: Float,
    /** Unit vector toward the light (image plane, y down) and how sure that is; falls back to the photo's light side. */
    val lightX: Float, val lightY: Float, val lightConfidence: Float,
    /** A calm, bright top third. */
    val skyCalm: Float,
    val labels: List<String>,
)

/** Scene tendencies. They lean the sampling; they are never hard templates. */
enum class ClockMood(val label: String) {
    Mountain("Mountain"), Portrait("Portrait"), Architecture("Architecture"), Ocean("Ocean"),
    Forest("Forest"), Minimal("Minimal"), Night("Night city"), Open("Open"),
}

/**
 * Procedural typography: composes a clock for each wallpaper instead of picking a template. It reads
 * the photo ([traits]), leans toward what kinds of type suit it ([tendencies]), samples many
 * [ClockStyle]s from a seeded generator, and lets the planner judge each one — legibility of every
 * numeral, the occlusion budget, where it fits — plus visual balance. The good, distinct ones are
 * kept in order: the first is shown; Regenerate steps through the rest.
 */
object ClockGenerator {
    @Immutable
    data class Generated(val style: ClockStyle, val placement: ClockPlacement, val score: Float)

    private const val SLACK = 0.30f
    const val CANDIDATES = 56
    internal const val FINALISTS = 10

    // ------------------------------------------------------------------------------------ reading

    fun traits(inp: ClockPlanner.Input, geometry: SceneGeometry? = null): SceneTraits {
        val m = inp.maps; val p = inp.profile
        val box = p.subjectBox?.takeIf { p.width > 0 && p.height > 0 }
        var calm = 0; var skyCalm = 0f
        for (k in m.busy.indices) if (m.busy[k] < 0.1f) calm++
        val third = SceneMaps.R / 3
        for (y in 0 until third) for (x in 0 until SceneMaps.C) {
            val k = y * SceneMaps.C + x
            if (m.busy[k] < 0.08f && m.luma[k] > 0.25f) skyCalm++
        }
        var nearN = 0f; var farN = 0f
        val spatial = inp.spatial
        if (spatial != null) for (j in 0 until 12) for (i in 0 until 8) {
            val d = spatial.near((i + 0.5f) / 8f, (j + 0.5f) / 12f)
            if (d > 0.66f) nearN++ else if (d < 0.33f) farN++
        }
        val lightConf = geometry?.lightConfidence ?: 0f
        val (lx, ly) = if (geometry != null && lightConf > 0.25f) geometry.lightX to geometry.lightY
            else p.lightSide.coerceIn(-1f, 1f) to -0.7f
        return SceneTraits(
            subject = p.subjectCoverage,
            subjectTop = box?.let { it.top / p.height.toFloat() } ?: -1f,
            subjectCenterX = box?.let { it.exactCenterX() / p.width } ?: -1f,
            subjectHeight = box?.let { it.height() / p.height.toFloat() } ?: 0f,
            empty = calm / m.busy.size.toFloat(),
            brightness = m.luma.average().toFloat(),
            warmth = m.warmth,
            texture = m.busy.average().toFloat(),
            colorfulness = m.sat.average().toFloat(),
            hasDepth = spatial != null, near = nearN / 96f, far = farN / 96f,
            lines = m.lines, balanceX = m.balanceX, balanceY = m.balanceY,
            horizon = geometry?.horizon ?: inp.read?.horizon,
            roll = geometry?.roll ?: 0f,
            lightX = lx, lightY = ly, lightConfidence = lightConf,
            skyCalm = skyCalm / (third * SceneMaps.C),
            labels = p.labels.map { it.first.lowercase() },
        )
    }

    fun tendencies(t: SceneTraits, autoFace: ClockFace): Map<ClockMood, Float> {
        fun any(vararg k: String) = t.labels.any { l -> k.any { l.contains(it) } }
        fun c(v: Float) = v.coerceIn(0f, 1.4f)
        val subjectTall = t.subjectHeight > 0.35f && abs(t.subjectCenterX - 0.5f) < 0.25f
        return mapOf(
            ClockMood.Mountain to c((if (any("mountain", "rock", "cliff", "hill", "glacier", "canyon", "volcano", "landscape", "valley")) 0.9f else 0f) +
                (if (t.subject > 0.1f && t.subjectTop in 0.15f..0.55f) 0.25f else 0f) + t.lines.level * 0.3f + t.far * 0.4f),
            ClockMood.Portrait to c((if (any("person", "face", "selfie", "portrait", "hair", "smile", "beard", "woman", "man", "child", "girl", "boy")) 1f else 0f) +
                (if (subjectTall && t.subject in 0.06f..0.5f) 0.35f else 0f)),
            ClockMood.Architecture to c((if (any("building", "architecture", "skyscraper", "tower", "city", "bridge", "interior", "house", "facade")) 0.8f else 0f) +
                t.lines.strength * 0.5f + abs(t.lines.lean) * 0.4f + t.lines.vertical * 0.3f),
            ClockMood.Ocean to c((if (autoFace == ClockFace.Water) 1.1f else 0f) +
                (if (any("sea", "ocean", "beach", "lake", "wave", "underwater", "coast", "water")) 0.6f else 0f)),
            ClockMood.Forest to c((if (any("forest", "tree", "woods", "jungle", "plant", "leaf", "garden")) 0.9f else 0f) +
                (if (t.texture > 0.22f) t.lines.vertical * 1.2f else 0f)),
            ClockMood.Minimal to c(((0.16f - t.texture) / 0.16f).coerceIn(0f, 1f) * t.empty * 1.1f +
                (if (any("art", "pattern", "abstract", "illustration", "minimal", "design")) 0.35f else 0f)),
            ClockMood.Night to c(if (t.brightness < 0.09f) 0.55f + (if (any("night", "city", "neon", "light", "street")) 0.45f else 0f) else 0f),
            ClockMood.Open to 0.35f + t.skyCalm * 0.3f,
        )
    }

    // ------------------------------------------------------------------------------------ sampling

    private class Recipe(
        val weight: IntRange, val width: ClosedFloatingPointRange<Float>, val figure: IntRange,
        val tracking: ClosedFloatingPointRange<Float>, val size: ClosedFloatingPointRange<Float>, val stacked: Float,
        val materials: List<Pair<ClockFace, Float>>, val depth: Boolean?, val opacity: ClosedFloatingPointRange<Float>,
        val gradient: ClosedFloatingPointRange<Float>, val outline: ClosedFloatingPointRange<Float>, val followLines: Float,
        val layered: Boolean = false,
    )

    private fun recipe(mood: ClockMood): Recipe = when (mood) {
        // Oversized, heavy numerals that can stand partly behind the ridge.
        ClockMood.Mountain -> Recipe(720..960, 96f..140f, 700..788, -0.03f..0f, 1.08f..1.32f, 0.55f,
            listOf(ClockFace.Poster to 3f, ClockFace.Monolith to 2f, ClockFace.Glass to 0.6f), true, 0.92f..1f, 0.4f..0.8f, 0.012f..0.03f, 0.3f, layered = true)
        // Thin type that can pass behind the head.
        ClockMood.Portrait -> Recipe(120..340, 80f..112f, 720..788, 0f..0.03f, 1.0f..1.25f, 0.5f,
            listOf(ClockFace.Poster to 2f, ClockFace.Outline to 2f, ClockFace.Glass to 1f), true, 0.85f..1f, 0.3f..0.7f, 0.012f..0.03f, 0f)
        // Upright, medium type sheared along the building's receding lines.
        ClockMood.Architecture -> Recipe(480..720, 78f..108f, 700..788, -0.01f..0.02f, 0.9f..1.15f, 0.25f,
            listOf(ClockFace.Poster to 2f, ClockFace.Outline to 1f, ClockFace.Lane to 1.5f, ClockFace.Monolith to 1f), null, 0.95f..1f, 0.3f..0.6f, 0.014f..0.03f, 1f)
        // Translucent, refractive digits.
        ClockMood.Ocean -> Recipe(560..820, 90f..125f, 700..760, 0f..0.02f, 0.95f..1.2f, 0.3f,
            listOf(ClockFace.Water to 3f, ClockFace.Glass to 2f), false, 0.8f..0.95f, 0.2f..0.5f, 0.012f..0.025f, 0f)
        // Tall, condensed figures between depth layers.
        ClockMood.Forest -> Recipe(480..760, 28f..62f, 740..788, -0.02f..0.01f, 1.05f..1.35f, 0.6f,
            listOf(ClockFace.Poster to 2f, ClockFace.Glass to 1f, ClockFace.Monolith to 0.6f), true, 0.9f..1f, 0.3f..0.7f, 0.012f..0.03f, 0.2f, layered = true)
        // Clean geometric type that matches the composition.
        ClockMood.Minimal -> Recipe(300..520, 100f..125f, 680..740, 0.02f..0.07f, 0.85f..1.05f, 0.2f,
            listOf(ClockFace.Poster to 2f, ClockFace.Outline to 1.5f), false, 0.95f..1f, 0f..0.3f, 0.01f..0.02f, 0f)
        // Restrained luminous outlines tinted by the city's own light.
        ClockMood.Night -> Recipe(180..380, 92f..120f, 700..760, 0.02f..0.06f, 0.85f..1.05f, 0.2f,
            listOf(ClockFace.Outline to 2f, ClockFace.Neon to 2f), null, 0.85f..0.95f, 0.5f..0.9f, 0.016f..0.035f, 0f)
        ClockMood.Open -> Recipe(380..900, 70f..130f, 680..788, -0.015f..0.04f, 0.9f..1.2f, 0.35f,
            listOf(ClockFace.Poster to 2f, ClockFace.Glass to 1.2f, ClockFace.Outline to 0.8f, ClockFace.Cloud to 1.5f, ClockFace.Window to 1f), null,
            0.92f..1f, 0.3f..0.7f, 0.012f..0.03f, 0.3f)
    }

    /** Materials with special needs appear only when the photo has what they need. */
    private fun allowed(face: ClockFace, t: SceneTraits, autoFace: ClockFace): Boolean = when (face) {
        ClockFace.Water -> autoFace == ClockFace.Water
        ClockFace.Lane -> autoFace == ClockFace.Lane
        ClockFace.Board -> autoFace == ClockFace.Board
        ClockFace.Cloud -> autoFace == ClockFace.Cloud || t.skyCalm > 0.6f && t.subject < 0.15f
        ClockFace.Window -> autoFace == ClockFace.Window || t.texture > 0.2f && t.colorfulness > 0.05f
        ClockFace.Neon -> autoFace == ClockFace.Neon || t.brightness < 0.1f
        else -> true
    }

    private fun Random.inRange(r: ClosedFloatingPointRange<Float>) = r.start + nextFloat() * (r.endInclusive - r.start)
    private fun Random.inRange(r: IntRange) = r.first + nextInt(r.last - r.first + 1)
    private fun <T> Random.weighted(items: List<Pair<T, Float>>): T {
        val total = items.sumOf { it.second.toDouble() }.toFloat()
        var x = nextFloat() * total
        for ((v, w) in items) { x -= w; if (x <= 0f) return v }
        return items.last().first
    }

    /** One style from [seed]. Pure: the same inputs and seed always give the same style. */
    fun sample(seed: Int, t: SceneTraits, moods: Map<ClockMood, Float>, mode: ClockMode, autoFace: ClockFace, fixed: ClockFace?): ClockStyle {
        val rnd = Random(seed)
        val mood = rnd.weighted(moods.entries.map { it.key to it.value.coerceAtLeast(0.02f) })
        val r = recipe(mood)
        val material = fixed ?: run {
            val options = (r.materials + (autoFace to 1.2f)).filter { allowed(it.first, t, autoFace) }
            if (options.isEmpty()) autoFace else rnd.weighted(options)
        }
        val stackedOdds = when (mode) { ClockMode.Subtle -> r.stacked * 0.3f; ClockMode.Balanced -> r.stacked; ClockMode.Expressive -> r.stacked + 0.3f }
        val stacked = material != ClockFace.Lane && rnd.nextFloat() < stackedOdds
        // Perspective: shear along the receding lines, roll with a tilted horizon; both capped so the time reads.
        val skew = (t.lines.lean * 0.14f * r.followLines * t.lines.strength.coerceAtLeast(0.3f) + (rnd.nextFloat() - 0.5f) * 0.02f)
            .coerceIn(-ClockStyle.MAX_SKEW, ClockStyle.MAX_SKEW)
        val tiltLines = if (t.lines.strength > 0.3f && abs(t.lines.angle) < 0.14f) Math.toDegrees(t.lines.angle.toDouble()).toFloat() else 0f
        val horizonRoll = Math.toDegrees(t.roll.toDouble()).toFloat().takeIf { abs(it) in 0.8f..9f } ?: tiltLines
        val rotation = (horizonRoll * 0.6f * (0.4f + r.followLines)).coerceIn(-ClockStyle.MAX_ROTATION, ClockStyle.MAX_ROTATION)
        // The shadow falls away from the photo's light.
        val shadowAngle = atan2(-t.lightY, -t.lightX).takeIf { t.lightConfidence > 0.25f } ?: atan2(1f, -t.lightX * 0.8f)
        val weight = rnd.inRange(r.weight).let { if (material == ClockFace.Outline || material == ClockFace.Neon) min(it, 520) else it }
        val layered = r.layered && t.hasDepth && stacked.not() && rnd.nextFloat() < 0.5f
        return ClockStyle(
            seed = seed, material = material,
            weight = (weight / 20) * 20,
            width = ((rnd.inRange(r.width)) / 4f).toInt() * 4f,
            figureHeight = (rnd.inRange(r.figure) / 20) * 20,
            grade = if (t.brightness < 0.1f) -40 else 0,
            tracking = (rnd.inRange(r.tracking) * 200f).toInt() / 200f,
            size = rnd.inRange(r.size) * (if (mode == ClockMode.Subtle) 0.9f else 1f),
            arrangement = if (stacked) ClockArrangement.Stacked else ClockArrangement.Line,
            skew = skew, rotation = rotation,
            // Warm photos carry more of their own colour into the type; cool ones stay cleaner.
            gradient = (rnd.inRange(r.gradient) + t.warmth * 0.12f).coerceIn(0f, 1f), opacity = rnd.inRange(r.opacity),
            shadowAngle = shadowAngle, shadow = 0.35f + rnd.nextFloat() * 0.35f,
            outline = rnd.inRange(r.outline),
            depth = r.depth,
            // Two depth layers for a split clock: hours behind the middle distance, minutes behind only the nearest.
            hoursLayer = if (layered) ClockLayer.Middle else null,
            minutesLayer = if (layered) ClockLayer.Near else null,
            mood = mood.label,
        )
    }

    // ------------------------------------------------------------------------------------ judging

    /** The planner's verdict plus balance and how well the style fits what it was made for. */
    fun score(style: ClockStyle, placement: ClockPlacement, t: SceneTraits, moods: Map<ClockMood, Float>): Float {
        var cost = placement.quality
        // Visual balance: sit opposite the picture's weight rather than piling onto it.
        val cx = (placement.split?.let { (it.hours.x + it.minutes.x) / 2f } ?: placement.x) * 2f - 1f
        cost += 0.07f * max(0f, cx * t.balanceX)
        if (style.depth == true) cost += if (placement.hasOcclusion) -0.04f else 0.03f
        // Thin and see-through materials need calmer ground.
        if (style.material == ClockFace.Outline || style.material == ClockFace.Neon || style.material == ClockFace.Glass) cost += t.texture * 0.3f
        if (style.weight < 300) cost += t.texture * 0.25f
        cost -= 0.05f * (moods.entries.firstOrNull { it.key.label == style.mood }?.value ?: 0f).coerceAtMost(1f)
        return cost
    }

    /** Distinct enough to be worth a Regenerate: a different material, arrangement, type, split, depth or place. */
    fun distinct(a: Generated, b: Generated): Boolean {
        val s = a.style; val o = b.style
        return s.material != o.material || s.arrangement != o.arrangement || abs(s.weight - o.weight) >= 150 ||
            abs(s.width - o.width) >= 20f || (a.placement.split == null) != (b.placement.split == null) ||
            a.placement.hasOcclusion != b.placement.hasOcclusion ||
            abs(a.placement.x - b.placement.x) >= 0.3f || abs(a.placement.y - b.placement.y) >= 0.1f
    }

    /**
     * Samples [count] styles for this photo and keeps the good, distinct ones, best first. [fixed] keeps one
     * material (the user picked a face) and varies only the type. Call off the main thread.
     */
    fun generate(
        base: ClockPlanner.Input, autoFace: ClockFace, fixed: ClockFace? = null, geometry: SceneGeometry? = null,
        seed: Int = base.profile.id.hashCode(), count: Int = CANDIDATES,
    ): List<Generated> {
        val t = traits(base, geometry)
        val moods = tendencies(t, autoFace)
        // Treat each wallpaper independently; callers' manual pose remains a separate input.
        val scene = RectProxy(base)
        val samples = (0 until count.coerceIn(0, 80)).map { i ->
            sample(seed * 31 + i * 7919, t, moods, base.mode, autoFace, fixed)
        }
        val shortlist = diverseShortlist(samples, FINALISTS, { scene.cost(it, moods) }, ::styleDistinct)
        val scored = shortlist.mapNotNull { style ->
            // The planner's exact atlas pass checks all ten digits in every slot, a conservative
            // bound on all HH:MM combinations, including especially wide and fragile times.
            val placement = runCatching { ClockPlanner.plan(base.with(style, coarse = true)) }.getOrNull() ?: return@mapNotNull null
            Generated(style, placement, score(style, placement, t, moods))
        }.sortedWith(compareBy({ it.placement.contrast > ClockPlanner.LEGIBLE }, { it.score }))
        val best = scored.firstOrNull() ?: return emptyList()
        val kept = ArrayList<Generated>()
        for (g in scored) {
            if (g !== best && (g.placement.contrast > ClockPlanner.LEGIBLE || g.score > best.score + SLACK)) continue
            if (kept.all { distinct(it, g) }) kept += g
        }
        return kept
    }

    private fun styleDistinct(a: ClockStyle, b: ClockStyle): Boolean =
        a.material != b.material || a.arrangement != b.arrangement ||
            abs(a.weight - b.weight) >= 150 || abs(a.width - b.width) >= 20f || a.depth != b.depth

    /** Quantized, cheap footprint probes. Deliberately no fonts, atlas work, depth inference or bitmaps. */
    private class RectProxy(private val input: ClockPlanner.Input) {
        private val cached = hashMapOf<Pair<Int, Int>, Float>()
        fun cost(style: ClockStyle, moods: Map<ClockMood, Float>): Float {
            val stacked = style.arrangement == ClockArrangement.Stacked
            val w = ((if (stacked) 0.36f else 0.66f) * style.width / 100f * style.size).coerceIn(0.18f, 0.89f)
            val h = ((if (stacked) 0.24f else 0.12f) * style.size * (style.figureHeight / 740f)).coerceIn(0.06f, 0.34f)
            val key = (w * 20).toInt() to (h * 30).toInt()
            val regionCost = cached.getOrPut(key) { probe(key.first / 20f, key.second / 30f) }
            val fit = moods.entries.firstOrNull { it.key.label == style.mood }?.value ?: 0f
            val thin = if (style.weight < 400) 0.06f else 0f
            return regionCost * (1f + thin) - fit * 0.04f
        }

        private fun probe(w: Float, h: Float): Float {
            var best = Float.POSITIVE_INFINITY
            val top = (input.safeTopPx / input.screenH.coerceAtLeast(1f)).coerceIn(0.05f, 0.65f)
            val bottom = 0.80f - max(0.085f, input.reserveBottomRowPx / input.screenH.coerceAtLeast(1f))
            val travel = bottom - h - top
            if (travel < 0f) return best
            val subject = input.profile.subjectFine
            val map = input.maps
            repeat(7) { row -> repeat(5) { col ->
                val x = 0.05f + (0.90f - w) * col / 4f
                val y = top + travel * row / 6f
                var bright = 0f; var dark = 0f; var busy = 0f; var overlap = 0f
                repeat(3) { j -> repeat(5) { i ->
                    val sx = ((x + w * (i + 0.5f) / 5f) * SceneMaps.C).toInt().coerceIn(0, SceneMaps.C - 1)
                    val sy = ((y + h * (j + 0.5f) / 3f) * SceneMaps.R).toInt().coerceIn(0, SceneMaps.R - 1)
                    val at = sy * SceneMaps.C + sx
                    val luma = map.luma[at]
                    bright += (1f - (0.93f / (luma + 0.05f)) / 4.5f).coerceIn(0f, 1f)
                    dark += (1f - ((luma + 0.05f) / 0.075f) / 4.5f).coerceIn(0f, 1f)
                    busy += map.busy[at]
                    overlap += subject.getOrElse(at) { 0f }
                } }
                best = min(best, (min(bright, dark) + 0.28f * busy + 0.32f * overlap) / 15f)
            } }
            return best
        }
    }

    /** The planning input for [style]: its material, its type, and a depth wish of "keep clear" when it has one. */
    fun ClockPlanner.Input.with(style: ClockStyle?, coarse: Boolean = this.coarse): ClockPlanner.Input = ClockPlanner.Input(
        context, maps, profile, read, mode, style?.material ?: face,
        if (style?.depth == false) tweak.copy(depth = false) else tweak,
        depthAllowed, screenW, screenH, spPx, dp, splitAuto, splitAnywhere, safeTopPx, spatial, positionPrior,
        protectDepthSubject, perspectiveAllowed, reserveBottomRowPx, anchorUsesDepth,
        comparePlacements = comparePlacements && !coarse, style = style, coarse = coarse,
    )
}

/** Keep a couple of promising similar styles, then use most of the budget on visible alternatives. */
internal fun <T> diverseShortlist(
    entries: List<T>, limit: Int, score: (T) -> Float, distinct: (T, T) -> Boolean,
): List<T> {
    if (limit < 1 || entries.isEmpty()) return emptyList()
    val ranked = entries.map { it to score(it) }.filter { it.second.isFinite() }.sortedBy { it.second }.map { it.first }
    val eligible = ranked.ifEmpty { entries }
    val picked = eligible.take(minOf(limit, 2)).toMutableList()
    for (entry in eligible) {
        if (picked.size >= limit) break
        if (entry !in picked && picked.all { distinct(it, entry) }) picked += entry
    }
    for (entry in eligible) {
        if (picked.size >= limit) break
        if (entry !in picked) picked += entry
    }
    return picked
}
