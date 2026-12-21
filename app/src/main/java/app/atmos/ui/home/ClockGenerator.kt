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

    /** At least this many styles are judged; more while the time budget lasts, up to [MAX_CANDIDATES]. */
    const val CANDIDATES = 24
    const val MAX_CANDIDATES = 48
    private const val BUDGET_MS = 320L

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

    /**
     * Leans the tendencies with what the wallpaper is understood to show, when it has been read. The photo's
     * own measurements stay in charge: a concept only adds up to a third of a mood's weight.
     */
    fun blend(moods: Map<ClockMood, Float>, semantics: app.atmos.wallpaper.SceneSemantics?): Map<ClockMood, Float> {
        if (semantics == null || semantics.concepts.isEmpty()) return moods
        fun s(vararg ids: String) = ids.maxOf { semantics.score(it) }
        val lean = mapOf(
            ClockMood.Mountain to s("mountain", "landscape", "snow", "desert"),
            ClockMood.Portrait to s("portrait", "animal"),
            ClockMood.Architecture to s("architecture", "city", "interior", "car"),
            ClockMood.Ocean to s("ocean", "beach", "water"),
            ClockMood.Forest to s("forest", "flowers"),
            ClockMood.Minimal to s("minimal", "abstract", "graphic", "monochrome", "pastel"),
            ClockMood.Night to s("night", "neon", "cyberpunk", "space"),
            ClockMood.Open to s("sky", "fog", "calm", "sunset"),
        )
        return moods.mapValues { (k, v) -> (v + (lean[k] ?: 0f).coerceIn(0f, 1f) * 0.45f).coerceAtMost(1.4f) }
    }

    // ------------------------------------------------------------------------------------ sampling

    /** Materials with special needs appear when the photo has what they need (or is understood to). */
    internal fun allowed(face: ClockFace, t: SceneTraits, autoFace: ClockFace, intent: DesignIntent? = null): Boolean = when (face) {
        ClockFace.Water -> autoFace == ClockFace.Water || (intent?.materials?.get(ClockFace.Water) ?: 0f) > 0.6f ||
            (t.horizon != null && t.horizon in 0.25f..0.7f && t.skyCalm > 0.3f)
        ClockFace.Lane -> autoFace == ClockFace.Lane
        ClockFace.Board -> autoFace == ClockFace.Board
        ClockFace.Cloud -> autoFace == ClockFace.Cloud || (t.skyCalm > 0.45f && t.subject < 0.25f) || (intent?.materials?.get(ClockFace.Cloud) ?: 0f) > 0.5f
        ClockFace.Window -> autoFace == ClockFace.Window || t.texture > 0.16f && t.colorfulness > 0.04f || (intent?.materials?.get(ClockFace.Window) ?: 0f) > 0.5f
        ClockFace.Neon -> autoFace == ClockFace.Neon || t.brightness < 0.16f || (intent?.glow ?: 0f) > 0.55f && t.brightness < 0.3f
        else -> true
    }

    private fun Random.gauss(): Float {
        // Sum of uniforms: bell-shaped, bounded, cheap.
        return (nextFloat() + nextFloat() + nextFloat() + nextFloat() - 2f) * 0.866f
    }

    /**
     * Weighted, evenly spread choices: over [n] picks each option appears in proportion to its weight,
     * interleaved, instead of whatever a run of dice gives (which let one material take 70% of the pool).
     */
    internal fun <T> spread(weights: Map<T, Float>, n: Int, rnd: Random): List<T> {
        val opts = weights.entries.filter { it.value > 0.01f }.sortedBy { it.key.toString() }
        if (opts.isEmpty()) return emptyList()
        val total = opts.sumOf { it.value.toDouble() }.toFloat()
        val acc = FloatArray(opts.size) { rnd.nextFloat() * opts[it].value }
        return List(n) {
            for (k in opts.indices) acc[k] += opts[k].value
            val pick = acc.indices.maxBy { acc[it] }
            acc[pick] -= total
            opts[pick].key
        }
    }

    /** Which side of the screen is free: away from the subject, else away from the picture's weight. */
    private fun freeSide(t: SceneTraits, rnd: Random): Float = when {
        t.subjectCenterX >= 0f && abs(t.subjectCenterX - 0.5f) > 0.1f -> if (t.subjectCenterX > 0.5f) 0f else 1f
        abs(t.balanceX) > 0.15f -> if (t.balanceX > 0f) 0f else 1f
        else -> if (rnd.nextBoolean()) 0f else 1f
    }

    /**
     * One style from [seed] for a [layout] and [material], sampled around the brief in [intent]. Pure: the
     * same inputs always give the same style. [reach] widens the spread (later Regenerate rounds).
     */
    fun sample(
        seed: Int, t: SceneTraits, intent: DesignIntent, mode: ClockMode, autoFace: ClockFace, fixed: ClockFace?,
        layout: ClockComposeLayout, material: ClockFace?, mood: String = "", reach: Float = 1f,
    ): ClockStyle {
        val rnd = Random(seed)
        val mat = fixed ?: material ?: autoFace
        val adv = (intent.adventure * reach).coerceIn(0f, 1.4f)
        val arrangement = when {
            mat == ClockFace.Lane -> ClockArrangement.Line
            layout.arrangement != null && rnd.nextFloat() > 0.12f * adv -> layout.arrangement
            else -> if (rnd.nextFloat() < when (mode) { ClockMode.Subtle -> 0.15f; ClockMode.Balanced -> 0.35f; ClockMode.Expressive -> 0.55f })
                ClockArrangement.Stacked else ClockArrangement.Line
        }
        val stacked = arrangement == ClockArrangement.Stacked
        var weight = 560f + 300f * intent.weight + rnd.gauss() * (110f + 150f * adv)
        if (mat == ClockFace.Outline || mat == ClockFace.Neon) weight = min(weight, 520f)
        if (mat == ClockFace.Monolith) weight = max(weight, 620f)
        val width = (100f + 34f * intent.width + (if (layout == ClockComposeLayout.Column) -24f else if (layout == ClockComposeLayout.Crown) 8f else 0f) +
            rnd.gauss() * (10f + 16f * adv)).coerceIn(28f, 148f)
        val tracking = (0.012f + 0.026f * intent.tracking + rnd.gauss() * 0.012f * (0.6f + adv) - (if (stacked) 0.01f else 0f)).coerceIn(-0.035f, 0.075f)
        val scaleFrom = layout.scale.start + (layout.scale.endInclusive - layout.scale.start) * rnd.nextFloat()
        val size = (scaleFrom * (1f + 0.14f * intent.scale) * (if (mode == ClockMode.Subtle) 0.9f else 1f)).coerceIn(0.7f, 1.5f)
        // Perspective: shear along the receding lines, roll with a tilted horizon; both capped so the time reads.
        val follow = (0.3f + 0.7f * t.lines.strength).coerceIn(0f, 1f)
        val skew = (t.lines.lean * 0.14f * follow + rnd.gauss() * 0.012f * adv).coerceIn(-ClockStyle.MAX_SKEW, ClockStyle.MAX_SKEW)
        val tiltLines = if (t.lines.strength > 0.3f && abs(t.lines.angle) < 0.14f) Math.toDegrees(t.lines.angle.toDouble()).toFloat() else 0f
        val horizonRoll = Math.toDegrees(t.roll.toDouble()).toFloat().takeIf { abs(it) in 0.8f..9f } ?: tiltLines
        val rotation = (horizonRoll * 0.6f * (0.5f + 0.5f * follow)).coerceIn(-ClockStyle.MAX_ROTATION, ClockStyle.MAX_ROTATION)
        // The shadow falls away from the photo's light, softer for soft pictures.
        val shadowAngle = atan2(-t.lightY, -t.lightX).takeIf { t.lightConfidence > 0.25f } ?: atan2(1f, -t.lightX * 0.8f)
        val see = mat == ClockFace.Glass || mat == ClockFace.Water || mat == ClockFace.Cloud
        val opacity = if (see) 1f else (1f - 0.22f * intent.translucency - rnd.nextFloat() * 0.07f * adv).coerceIn(0.72f, 1f)
        val gradient = (0.28f + 0.32f * intent.softness + 0.22f * max(intent.warmth, 0f) + 0.15f * intent.glow + rnd.gauss() * 0.13f).coerceIn(0f, 1f)
        val outline = (0.011f + 0.02f * (1f - intent.softness) + 0.012f * intent.glow + rnd.nextFloat() * 0.008f).coerceIn(0.008f, 0.05f)
        val shadow = (0.22f + 0.38f * (1f - intent.softness) * (1f - 0.5f * intent.glow) + rnd.nextFloat() * 0.18f).coerceIn(0.1f, 0.8f)
        val depth = when (layout) { ClockComposeLayout.Around -> true; ClockComposeLayout.Low, ClockComposeLayout.Corner -> false; else -> null }
        val layered = layout == ClockComposeLayout.Around && t.hasDepth && !stacked && rnd.nextFloat() < 0.55f
        val zoneX = when {
            layout.sided -> freeSide(t, rnd)
            layout == ClockComposeLayout.Around -> null
            layout == ClockComposeLayout.Low || layout == ClockComposeLayout.Crown -> if (rnd.nextFloat() < 0.35f * adv) freeSide(t, rnd) else 0.5f
            else -> 0.5f
        }
        val zoneY = layout.zoneY?.let { (it + rnd.gauss() * 0.03f).coerceIn(0.06f, 0.66f) }
        return ClockStyle(
            seed = seed, material = mat,
            weight = ((weight.toInt().coerceIn(100, 1000)) / 20) * 20,
            width = (width / 4f).toInt() * 4f,
            figureHeight = ((if (stacked || layout == ClockComposeLayout.Column) 740 + rnd.nextInt(49) else 690 + rnd.nextInt(99)) / 20) * 20,
            grade = if (t.brightness < 0.1f) -40 else 0,
            tracking = (tracking * 200f).toInt() / 200f,
            size = size, arrangement = arrangement, skew = skew, rotation = rotation,
            gradient = gradient, opacity = opacity, shadowAngle = shadowAngle, shadow = shadow, outline = outline,
            depth = depth,
            // Two depth layers for a split clock: hours behind the middle distance, minutes behind only the nearest.
            hoursLayer = if (layered) ClockLayer.Middle else null,
            minutesLayer = if (layered) ClockLayer.Near else null,
            mood = mood, layout = layout.name, zoneX = zoneX, zoneY = zoneY, split = layout.split,
        )
    }

    // ------------------------------------------------------------------------------------ judging

    /**
     * The planner's verdict (legibility, calm ground, occlusion), balanced against how well the result fits
     * the brief and keeps its layout. Readability is a hard bar ([ClockPlanner.LEGIBLE]); above it,
     * composition counts as much as a slightly cleaner patch.
     */
    fun score(style: ClockStyle, placement: ClockPlacement, t: SceneTraits, intent: DesignIntent): Float {
        var cost = placement.quality * 0.62f
        // Visual balance: sit opposite the picture's weight rather than piling onto it.
        val cx = (placement.split?.let { (it.hours.x + it.minutes.x) / 2f } ?: placement.x) * 2f - 1f
        cost += 0.06f * max(0f, cx * t.balanceX)
        if (style.depth == true) cost += if (placement.hasOcclusion) -0.05f else 0.04f
        // Thin and see-through materials need calmer ground.
        if (style.material == ClockFace.Outline || style.material == ClockFace.Neon || style.material == ClockFace.Glass) cost += t.texture * 0.11f
        if (style.weight < 300) cost += t.texture * 0.2f
        // Fit to the brief.
        cost += 0.05f * abs((style.weight - 560f) / 300f - intent.weight).coerceAtMost(2f)
        cost += 0.035f * abs((style.width - 100f) / 34f - intent.width).coerceAtMost(2f)
        val topMaterial = intent.materials.values.maxOrNull()?.coerceAtLeast(0.01f) ?: 1f
        cost -= 0.13f * ((intent.materials[style.material] ?: 0f) / topMaterial)
        // Reward fitting the actual photograph, not simply appearing often in the sample pool.
        val layout = ClockComposeLayout.entries.firstOrNull { it.name == style.layout }
        val preference = intent.layouts[layout] ?: 0f
        val best = intent.layouts.values.maxOrNull()?.coerceAtLeast(0.01f) ?: 1f
        cost -= 0.13f * preference / best
        // A layout the planner had to abandon is not that layout: it should not pose as one.
        style.zoneY?.let { zone -> cost += max(0f, abs(placement.y + 0.06f - zone) - 0.1f) * 0.35f }
        if (style.split == true && placement.split == null) cost += 0.08f
        return cost
    }

    /** Distinct enough to be worth a Regenerate: something you can see at a glance, not a few weight units. */
    fun distinct(a: Generated, b: Generated): Boolean = ClockDistance.total(a, b) >= 0.12f

    /**
     * Composes clocks for this photo: samples layouts and materials evenly in proportion to the brief, plans
     * each, keeps the legible ones and orders them as a Regenerate plan (see [order]). [avoid] are designs
     * already shown: a later round explores away from them. Call off the main thread.
     */
    fun generate(
        base: ClockPlanner.Input, autoFace: ClockFace, fixed: ClockFace? = null, geometry: SceneGeometry? = null,
        seed: Int = base.profile.id.hashCode(), count: Int = CANDIDATES, budgetMs: Long = BUDGET_MS,
        semantics: app.atmos.wallpaper.SceneSemantics? = null, avoid: List<Generated> = emptyList(), round: Int = 0,
    ): List<Generated> {
        val t = traits(base, geometry)
        val moods = blend(tendencies(t, autoFace), semantics)
        val mood = moods.maxByOrNull { it.value }?.key?.label.orEmpty()
        val brief = DesignIntent.of(t, semantics, base.mode, autoFace)
        val spaces = clockSpaces(base)
        val intent = brief.copy(layouts = brief.layouts.mapValues { (layout, value) ->
            val room = spaces[layout]?.room ?: return@mapValues value
            value * (0.35f + 0.85f * room)
        })
        val rnd = Random(seed * 17 + round)
        val limit = max(count, MAX_CANDIDATES)
        val layouts = spread(intent.layouts.filterKeys { it != ClockComposeLayout.Around || base.splitAuto }, limit, rnd)
        val materials = if (fixed != null) emptyList() else spread(intent.materials.filterKeys { allowed(it, t, autoFace, intent) }, limit, rnd).shuffled(rnd)
        val reach = 1f + 0.25f * round
        val started = android.os.SystemClock.elapsedRealtime()
        val raw = ArrayList<Generated>(limit)
        var i = 0
        while (i < limit && (i < count || android.os.SystemClock.elapsedRealtime() - started < budgetMs)) {
            val layout = layouts.getOrElse(i) { ClockComposeLayout.Crown }
            val sampled = sample(seed * 31 + i * 7919 + round * 104729, t, intent, base.mode, autoFace, fixed, layout, materials.getOrNull(i), mood, reach)
            val space = spaces[layout]
            val style = if (space == null) sampled else sampled.copy(
                zoneX = if (layout.sided && t.subjectCenterX >= 0f) sampled.zoneX else space.x,
                zoneY = space.y * 0.82f + (sampled.zoneY ?: space.y) * 0.18f,
            )
            i++
            val placement = runCatching { ClockPlanner.plan(base.with(style, coarse = true)) }.getOrNull() ?: continue
            raw += Generated(style, placement, score(style, placement, t, intent))
        }
        val legible = raw.filter { it.placement.contrast <= ClockPlanner.LEGIBLE }.ifEmpty { raw.sortedBy { it.placement.contrast }.take(3) }
        return order(legible, intent, avoid)
    }

    /**
     * A Regenerate plan: the best design first, then each step changes what this kind of picture should
     * explore next (its own order of composition, subject, typography, material, experiment), staying as
     * good as it can while differing from *every* design already shown, including [avoid].
     */
    fun order(pool: List<Generated>, intent: DesignIntent, avoid: List<Generated> = emptyList(), max: Int = 14): List<Generated> {
        if (pool.isEmpty()) return emptyList()
        val sorted = pool.sortedBy { it.score }
        val best = sorted.first().score
        val chosen = ArrayList<Generated>()
        val seen = avoid.toMutableList()
        chosen += sorted.firstOrNull { g -> avoid.all { distinct(g, it) } } ?: return emptyList()
        var step = 0
        while (chosen.size < max) {
            val axis = intent.axes[step % intent.axes.size]
            step++
            val slack = if (axis == ExploreAxis.Experimental) 0.65f else 0.42f
            seen += chosen.last()
            val distances = sorted.asSequence().filter { it.score <= best + slack && it !in chosen }
                .associateWith { g -> seen.minOf { ClockDistance.total(g, it) } }
            val open = distances.keys.filter { distances.getValue(it) >= 0.12f }
            if (open.isEmpty()) break
            val along = open.filter { g -> seen.all { ClockDistance.along(axis, g, it) >= 0.35f } }
            val pick = (along.ifEmpty { open }).minBy { g -> g.score - 0.3f * distances.getValue(g) - (if (axis == ExploreAxis.Experimental) 0.2f * distances.getValue(g) else 0f) }
            chosen += pick
            if (step > max * 3) break
        }
        return chosen
    }

    /** The planning input for [style]: its material, its type, and a depth wish of "keep clear" when it has one. */
    fun ClockPlanner.Input.with(style: ClockStyle?, coarse: Boolean = this.coarse): ClockPlanner.Input = ClockPlanner.Input(
        context, maps, profile, read, mode, style?.material ?: face,
        if (style?.depth == false) tweak.copy(depth = false) else tweak,
        depthAllowed, screenW, screenH, spPx, dp, splitAuto, splitAnywhere, safeTopPx, spatial, positionPrior,
        protectDepthSubject, perspectiveAllowed, reserveBottomRowPx, anchorUsesDepth,
        comparePlacements = comparePlacements && !coarse, style = style, coarse = coarse, ergonomics = ergonomics,
    )
}
