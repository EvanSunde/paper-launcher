package app.atmos.ui.home

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import app.atmos.core.color.OkLch
import app.atmos.data.ClockMode
import app.atmos.data.ClockTweak
import app.atmos.ui.clock.ClockFace
import app.atmos.ui.clock.DigitAtlas
import app.atmos.ui.clock.SceneRead
import app.atmos.wallpaper.SceneProfile
import app.atmos.wallpaper.SpatialMap
import app.atmos.data.ClockPositionPrior
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The wallpaper as the planner sees it: a 24 x 48 grid over the screen with, per cell, the real
 * luminance (linear, as contrast is measured), how busy it is (fine detail), and its colour.
 */
class SceneMaps private constructor(val luma: FloatArray, val busy: FloatArray, val sat: FloatArray, val hue: FloatArray) {
    companion object {
        const val C = 24
        const val R = 48
        private val cache = WeakHashMap<Bitmap, SceneMaps>()

        fun of(b: Bitmap): SceneMaps = synchronized(cache) { cache[b] } ?: build(b).also { synchronized(cache) { cache[b] = it } }

        private fun build(b: Bitmap): SceneMaps {
            val w = C * 4; val h = R * 4
            val small = Bitmap.createScaledBitmap(b, w, h, true)
            val px = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
            if (small !== b) small.recycle()
            fun lin(c: Int) = (c / 255f).let { if (it <= 0.04045f) it / 12.92f else ((it + 0.055f) / 1.055f).pow(2.4f) }
            val lum = FloatArray(w * h) { i -> val c = px[i]; 0.2126f * lin((c shr 16) and 255) + 0.7152f * lin((c shr 8) and 255) + 0.0722f * lin(c and 255) }
            val luma = FloatArray(C * R); val busy = FloatArray(C * R); val sat = FloatArray(C * R); val hue = FloatArray(C * R)
            for (cy in 0 until R) for (cx in 0 until C) {
                var l = 0f; var d = 0f; var rr = 0f; var gg = 0f; var bb = 0f
                for (y in cy * 4 until cy * 4 + 4) for (x in cx * 4 until cx * 4 + 4) {
                    val i = y * w + x
                    l += lum[i]
                    // Perceptual edge strength: detail is what makes text hard to read.
                    if (x + 1 < w) d += abs(sqrt(lum[i]) - sqrt(lum[i + 1]))
                    if (y + 1 < h) d += abs(sqrt(lum[i]) - sqrt(lum[i + w]))
                    val c = px[i]; rr += ((c shr 16) and 255) / 255f; gg += ((c shr 8) and 255) / 255f; bb += (c and 255) / 255f
                }
                val k = cy * C + cx
                luma[k] = l / 16f; busy[k] = (d / 32f * 4f).coerceAtMost(1f)
                val lch = OkLch.from(androidx.compose.ui.graphics.Color(rr / 16f, gg / 16f, bb / 16f))
                sat[k] = lch.c.toFloat(); hue[k] = lch.h.toFloat()
            }
            return SceneMaps(luma, busy, sat, hue)
        }
    }
}

/** Where one part of a split clock goes: its top-left (fractions of the screen) and its size. */
@Immutable
data class PartAt(val x: Float, val y: Float, val scale: Float, val behind: Boolean = false, val ink: InkPlan? = null)

/** Hours and minutes placed apart, around the subject. */
@Immutable
data class SplitPlan(val hours: PartAt, val minutes: PartAt)

/** Light or dark ink, decided from the actual pixels behind the text, and how much halo it needs. */
@Immutable
data class InkPlan(val light: Boolean, val halo: Float, val tintHue: Float? = null, val tintChroma: Float = 0f)

/**
 * Plans the clock for one wallpaper, from its pixels: which face suits it, where the clock reads best
 * (light, calm areas; never across busy detail), at what size it fits, whether a partial overlap with
 * the subject looks good (depth) or the clock should stay clear of it, whether hours and minutes should
 * part around the subject, and which ink stays readable on exactly what is behind the text.
 */
object ClockPlanner {
    class Input(
        val context: Context,
        val maps: SceneMaps,
        val profile: SceneProfile,
        val read: SceneRead?,
        val mode: ClockMode,
        val face: ClockFace,
        val tweak: ClockTweak,
        val depthAllowed: Boolean,
        val screenW: Float,
        val screenH: Float,
        /** px per sp. */
        val spPx: Float,
        val dp: Float,
        /** Auto may split the clock (a per-wallpaper "on" still forces it). */
        val splitAuto: Boolean = true,
        /** Split parts may sit anywhere in reading order, not only straight above/below or level. */
        val splitAnywhere: Boolean = true,
        val safeTopPx: Float = 0f,
        val spatial: SpatialMap? = null,
        val positionPrior: ClockPositionPrior? = null,
        val protectDepthSubject: Boolean = true,
        val perspectiveAllowed: Boolean = true,
        val reserveBottomRowPx: Float = 0f,
        val anchorUsesDepth: Boolean = false,
        val comparePlacements: Boolean = false,
    )

    private const val C = SceneMaps.C
    private const val R = SceneMaps.R

    // ------------------------------------------------------------------------------------ auto face

    /**
     * The face that fits this picture, judged from the picture itself first (a real waterline, a real
     * road, a dark scene with bright coloured lights, a calm open sky, a big subject) and from the
     * image labels second.
     */
    fun autoFace(p: SceneProfile, mode: ClockMode, read: SceneRead?, maps: SceneMaps, spatial: SpatialMap? = null): ClockFace {
        if (spatial != null) {
            val g = ClockDepthGeometry(spatial::near)
            val sky = g.region(0.12f, 0.08f, 0.76f, 0.24f)
            val lower = g.region(0.12f, 0.46f, 0.76f, 0.27f)
            val upperLuma = maps.luma.take(C * R / 3).average()
            if (mode != ClockMode.Subtle && sky.depth < 0.34f && sky.residual < 0.037f &&
                lower.depth > sky.depth + 0.23f && upperLuma > 0.22) return ClockFace.Cloud
            if (mode != ClockMode.Subtle && lower.surface.confidence > 0.55f &&
                maxOf(kotlin.math.abs(lower.surface.down), kotlin.math.abs(lower.surface.across)) > 0.18f) return ClockFace.Lane
            // Depth adds evidence; it does not replace the picture's own reading below (water,
            // night lights, a carved subject, a detailed picture shown through the digits...).
        }
        val labels = p.labels.map { it.first.lowercase() }
        fun any(vararg k: String) = labels.any { l -> k.any { l.contains(it) } }
        val meanL = maps.luma.average().toFloat()
        val meanBusy = maps.busy.average().toFloat()
        val meanSat = maps.sat.average().toFloat()
        val subj = p.subjectCoverage
        // Water: a level waterline with a band of blue-green below it, or a photo taken under water.
        val waterBand = read?.horizon?.let { hz ->
            val y0 = (hz * R).toInt() + 1; val y1 = (((read.waterBottom ?: (hz + 0.25f)).coerceAtMost(0.95f)) * R).toInt()
            if (y1 - y0 < 3) 0f else {
                var n = 0; var wet = 0
                for (y in y0 until y1) for (x in 0 until C) { val k = y * C + x; n++; if (maps.hue[k] in 170f..265f && maps.sat[k] > 0.025f) wet++ }
                wet / n.toFloat()
            }
        } ?: 0f
        val underwater = any("underwater", "coral", "reef", "aquarium", "scuba", "diving")
        if (mode != ClockMode.Subtle && (waterBand > 0.55f || (underwater && meanSat > 0.04f))) return ClockFace.Water
        // Road: a surface under the bottom-centre that narrows into the distance like a road does.
        val road = read?.road
        // The road geometry alone is not enough (a dark hillside narrows upward too): the picture must also
        // be recognised as a road, street or track.
        val roadWords = any("road", "street", "highway", "track", "runway", "asphalt", "lane", "racing", "crosswalk")
        if (mode != ClockMode.Subtle && roadWords && ((road != null && road.vanishY in 0.15f..0.7f) || read?.horizon != null)) return ClockFace.Lane
        // Night with lights: dark overall, with small bright coloured spots.
        val lights = maps.luma.indices.count { maps.luma[it] > 0.35f && maps.sat[it] > 0.08f } / maps.luma.size.toFloat()
        if (meanL < 0.06f && lights in 0.01f..0.25f) return ClockFace.Neon
        // Open sky in the top third: bright, calm, and nothing in the way.
        var skyCalm = 0f
        for (y in 0 until R / 3) for (x in 0 until C) { val k = y * C + x; if (maps.busy[k] < 0.08f && maps.luma[k] > 0.25f) skyCalm++ }
        skyCalm /= (R / 3 * C)
        if (skyCalm > 0.8f && subj < 0.12f && mode != ClockMode.Subtle && any("sky", "cloud", "sunset", "sunrise", "horizon", "beach", "field") ) return ClockFace.Cloud
        // A strong subject: a solid poster the subject can step in front of; massive forms get carved.
        if (subj > 0.12f && any("mountain", "rock", "cliff", "building", "skyscraper", "architecture", "tower", "monument", "statue", "canyon")) return ClockFace.Monolith
        if (subj > 0.06f) return ClockFace.Poster
        // A detailed, colourful picture without one subject: show it through the digits.
        if (meanBusy > 0.22f && meanSat > 0.05f && mode != ClockMode.Subtle) return ClockFace.Window
        if (meanBusy > 0.3f) return ClockFace.Glass
        if (any("airplane", "aircraft", "airport", "train", "railway", "bus")) return ClockFace.Board
        return if (mode == ClockMode.Subtle) ClockFace.Glass else ClockFace.Poster
    }

    // ------------------------------------------------------------------------------------ sizes

    private class Size(val w: Float, val h: Float)

    private fun measureWhole(inp: Input, face: ClockFace): Size {
        val px = face.sizeSp(inp.mode) * inp.spPx
        val stacked = face.stacked(inp.mode)
        val (w, cap) = DigitAtlas.clockEnvelope(inp.context, face.font(inp.mode), px, if (stacked) 2 else 4, !stacked)
        val gap = cap * (if (face == ClockFace.Monolith) 0.16f else 0.10f)
        return when (face) {
            ClockFace.Board -> {
                val (one, _) = DigitAtlas.clockEnvelope(inp.context, face.font(inp.mode), px, 1, false)
                Size(one * 1.18f * (if (stacked) 2.08f else 4.48f), cap * 1.5f * (if (stacked) 2.12f else 1f))
            }
            else -> {
                val tracking = if (face == ClockFace.Neon || face == ClockFace.Outline) px * 0.01f * (if (stacked) 1 else 4) else 0f
                Size(w + tracking, if (stacked) cap * 2 + gap else cap)
            }
        }
    }

    private fun measurePart(inp: Input, face: ClockFace): Size {
        val px = face.sizeSp(inp.mode) * inp.spPx * (if (inp.mode == ClockMode.Balanced) 1.25f else 1f)
        val (w, cap) = DigitAtlas.clockEnvelope(inp.context, face.font(inp.mode), px, 2, false)
        return Size(w, cap)
    }

    // ------------------------------------------------------------------------------------ scoring

    private class Stats(val legib: Float, val bestLight: Boolean, val bestContrast: Float, val subj: Float, val worstStrip: Float)

    /** Reads a rectangle (px) of the screen: how well text reads there, and how much subject is in it. */
    private fun stats(inp: Input, x: Float, y: Float, w: Float, h: Float, ignoreSubject: Boolean): Stats {
        val m = inp.maps; val sub = inp.profile.subjectFine
        val hasSub = sub.size == C * R
        val c0 = (x / inp.screenW * C).toInt().coerceIn(0, C - 1); val c1 = ((x + w) / inp.screenW * C).toInt().coerceIn(c0, C - 1)
        val r0 = (y / inp.screenH * R).toInt().coerceIn(0, R - 1); val r1 = ((y + h) / inp.screenH * R).toInt().coerceIn(r0, R - 1)
        val lums = FloatArray((c1 - c0 + 1) * (r1 - r0 + 1)); var n = 0
        var busy = 0f; var s = 0f; var cells = 0
        // Coverage per eighth of the clock (4 across x 2 down): no digit, and no half of a stacked clock,
        // may disappear behind the subject.
        val strips = FloatArray(8); val stripN = FloatArray(8)
        for (r in r0..r1) for (c in c0..c1) {
            val k = r * C + c
            val sv = if (hasSub) sub[k] else 0f
            s += sv; cells++
            val strip = ((c - c0) * 4 / (c1 - c0 + 1)).coerceIn(0, 3) + 4 * ((r - r0) * 2 / (r1 - r0 + 1)).coerceIn(0, 1)
            strips[strip] += sv; stripN[strip] += 1f
            // Where the subject will stand in front, the digits don't need to read against the background.
            if (!ignoreSubject && sv > 0.5f) continue
            lums[n++] = m.luma[k]; busy += m.busy[k]
        }
        if (n == 0) return Stats(0.5f, true, 4f, if (cells > 0) s / cells else 0f, 1f)
        val l = lums.copyOf(n).also { it.sort() }
        val dark = l[(n * 0.85f).toInt().coerceAtMost(n - 1)]  // light ink is limited by the brightest parts
        val bright = l[(n * 0.15f).toInt()]                   // dark ink by the darkest parts
        val cLight = 1.05f / (dark + 0.05f)
        val cDark = (bright + 0.05f) / 0.075f
        val best = max(cLight, cDark)
        val mean = l.average().toFloat()
        val spread = sqrt(l.fold(0f) { a, v -> a + (v - mean) * (v - mean) } / n)
        val legib = ((4.5f - best) / 4.5f).coerceIn(0f, 1f) * 1.2f + busy / n * 1.1f + spread * 1.5f
        var worst = 0f; for (i in 0..7) if (stripN[i] > 0) worst = max(worst, strips[i] / stripN[i])
        return Stats(legib, cLight >= cDark, best, if (cells > 0) s / cells else 0f, worst)
    }

    private fun depthCost(st: Stats): Float = when {
        st.subj < 0.04f -> 0.22f
        st.worstStrip > 0.7f -> (st.worstStrip - 0.7f) * 5f + 0.35f
        st.subj > 0.38f -> (st.subj - 0.38f) * 4f + 0.1f
        else -> -0.38f - st.subj * 0.3f
    }

    private data class GlyphRead(val cost: Float, val ink: InkPlan)

    /** Stable sample of every possible numeral in each slot. Contrast ignores hidden ink only. */
    private fun glyphRead(
        inp: Input, glyphs: List<FloatArray>, x: Float, y: Float, w: Float, h: Float,
        behind: Boolean, stacked: Boolean?, board: Boolean = false,
    ): GlyphRead? {
        val subject = inp.profile.subjectFine
        val hasSubject = subject.size == C * R
        val cols = if (stacked == false) 4 else 2
        val rows = if (stacked == true) 2 else 1
        val separator = if (cols == 4) 0.47f else 0f
        val advance = w / (cols + separator)
        val gap = if (rows == 2) 0.10f else 0f
        val cap = h / (rows + gap)
        var lightWorst = 0f
        var darkWorst = 0f
        var sumBusy = 0f
        var sumHidden = 0f
        var seen = 0
        for (row in 0 until rows) for (col in 0 until cols) {
            val gx = x + (col + if (cols == 4 && col >= 2) separator else 0f) * advance
            val gy = y + row * cap * (1f + gap)
            for (glyph in glyphs) {
                var hide = 0f; var count = 0
                var light = 0f; var dark = 0f; var visible = 0f
                var upper = 0f; var lower = 0f; var upperN = 0; var lowerN = 0
                for (i in glyph.indices step 2) {
                    val fx = if (board) glyph[i] * 0.75f + 0.125f else glyph[i]
                    val fy = if (board) glyph[i + 1] * 0.66f + 0.17f else glyph[i + 1]
                    val at = cell(inp, gx + fx * advance, gy + fy * cap)
                    val obscured = if (behind && hasSubject) ((subject[at] - 0.35f) / 0.5f).coerceIn(0f, 1f) else 0f
                    hide += obscured
                    if (fy < 0.5f) { upper += obscured; upperN++ } else { lower += obscured; lowerN++ }
                    val weight = 1f - obscured
                    val l = inp.maps.luma[at]
                    light += (1f - (0.93f / (l + 0.05f)) / 4.5f).coerceIn(0f, 1f) * weight
                    dark += (1f - ((l + 0.05f) / 0.075f) / 4.5f).coerceIn(0f, 1f) * weight
                    visible += weight
                    sumBusy += inp.maps.busy[at] * weight
                    count++
                }
                if (count == 0) continue
                val loss = hide / count
                if (behind && !allowsOcclusion(loss, upper / upperN.coerceAtLeast(1), lower / lowerN.coerceAtLeast(1))) return null
                if (visible > 0f) {
                    lightWorst = max(lightWorst, light / visible)
                    darkWorst = max(darkWorst, dark / visible)
                }
                sumHidden += hide
                seen += count
            }
        }
        if (seen == 0) return null
        val hidden = sumHidden / seen
        if (behind && hidden < 0.018f) return null // Do not spend a subject pass if no ink goes behind it.
        val contrastCost = min(lightWorst, darkWorst)
        val reward = if (behind) 0.11f + min(hidden, 0.18f) * 0.48f else 0f
        return GlyphRead(contrastCost * 0.72f + sumBusy / seen * 0.22f - reward,
            InkPlan(lightWorst <= darkWorst, (contrastCost * 1.25f).coerceIn(0f, 1f)))
    }

    /** Prefer one consistent depth plane behind the time, a little farther away. Never overrides legibility. */
    private fun planeCost(inp: Input, x: Float, y: Float, w: Float, h: Float): Float {
        val map = inp.spatial ?: return 0f
        var lo = 1f; var hi = 0f; var sum = 0f
        for (i in 0..2) for (j in 0..2) {
            val d = map.near((x + w * (i + 0.5f) / 3f) / inp.screenW, (y + h * (j + 0.5f) / 3f) / inp.screenH)
            lo = min(lo, d); hi = max(hi, d); sum += d
        }
        return (hi - lo) * 0.12f + (sum / 9f) * 0.045f
    }

    internal fun allowsOcclusion(loss: Float, upper: Float, lower: Float): Boolean =
        loss <= 0.31f && max(upper, lower) <= 0.59f

    private fun cell(inp: Input, x: Float, y: Float): Int =
        (y / inp.screenH * R).toInt().coerceIn(0, R - 1) * C +
            (x / inp.screenW * C).toInt().coerceIn(0, C - 1)

    // ------------------------------------------------------------------------------------ plan

    fun plan(inp: Input): ClockPlacement {
        val W = inp.screenW; val H = inp.screenH
        val geometry = inp.spatial?.let { ClockDepthGeometry(it::near) }
        val margin = 26f * inp.dp
        val top = max(inp.safeTopPx, H * 0.05f)
        val glanceRoom = max(H * 0.085f, inp.reserveBottomRowPx)
        val dockTop = H * 0.80f
        val face = inp.face
        val size = measureWhole(inp, face)
        val fitScale = ((W - 2 * margin) / size.w).coerceIn(0.01f, 1f)
        val hasSubject = inp.profile.subjectBox != null && inp.profile.subjectFine.size == C * R
        val depthFace = face != ClockFace.Window && face != ClockFace.Water && face != ClockFace.Lane
        val canDepth = inp.depthAllowed && hasSubject && (depthFace || inp.anchorUsesDepth && face == ClockFace.Lane) && inp.tweak.depth != false
        val anchor = inp.tweak.sceneAnchor
        val fixedX = anchor?.u ?: inp.tweak.xBias; val fixedY = anchor?.v ?: inp.tweak.y
        val maxScale = min((W - margin * 2) / (size.w * fitScale),
            (dockTop - glanceRoom - top).coerceAtLeast(1f) / (size.h * fitScale)).coerceAtLeast(0.01f)
        val requested = inp.tweak.scale.takeIf { inp.tweak.manualScale || abs(it - 1f) > 0.01f }
        // Sizes the clock may take, largest first. Auto prefers the larger ones only gently: the place
        // where the time reads best wins, not the biggest pose that still passes (that was 0.13-0.16).
        val modeLimit = when (inp.mode) {
            ClockMode.Expressive -> 1.12f
            ClockMode.Balanced -> 1.0f
            ClockMode.Subtle -> 0.94f
        }
        val scales = ClockFit.rungs(maxScale, modeLimit, requested)
        val largest = scales.first()

        class Cand(val cost: Float, val x: Float, val y: Float, val s: Float, val depth: Boolean)
        val shortlist = Array(scales.size * 2) { mutableListOf<Cand>() }
        val comparison = if (inp.comparePlacements && fixedX == null && fixedY == null) arrayOfNulls<Cand>(9) else null
        fun consider(x: Float, y: Float, s: Float, rung: Int, depth: Boolean) {
            val w = size.w * s * fitScale; val h = size.h * s * fitScale
            val st = stats(inp, x, y, w, h, ignoreSubject = !depth)
            val region = geometry?.region(x / W, y / H, w / W, h / H)
            var cost = st.legib + if (inp.protectDepthSubject) (region?.openCost ?: 0f) * (if (depth) 0.45f else 1f) else (region?.residual ?: 0f) * 0.12f
            cost += if (depth) depthCost(st) else st.subj * 0.9f
            if (fixedY == null) {
                // The waterline can favor a position, but shares the same legibility and bounds checks.
                val waterline = inp.read?.horizon?.takeIf { face == ClockFace.Water && it in 0.16f..0.67f }
                if (waterline != null) {
                    // Aim to put the bulk of the digits in the water, not just touch the horizon.
                    // At the same time, let a cluttered shore win on legibility when it has to.
                    val crossing = (waterline * H - y) / h.coerceAtLeast(1f)
                    cost += (abs(crossing - 0.27f) * 0.78f).coerceAtMost(0.88f)
                } else {
                    val target = if (face == ClockFace.Water) 0.53f - 0.28f * h / H else 0.1f
                    cost += abs(y / H - target) * (if (inp.mode == ClockMode.Expressive) 0.18f else 0.3f)
                }
            }
            val bias = if (W - 2 * margin - w < 1f) 0.5f else ((x - margin) / (W - 2 * margin - w)).coerceIn(0f, 1f)
            if (fixedX == null) cost += when { bias < 0.02f -> 0f; abs(bias - 0.5f) < 0.02f -> 0.015f; bias > 0.98f -> 0.03f; else -> 0.05f }
            if (fixedX == null) inp.positionPrior?.x?.let { cost += abs(bias - it) * 0.035f }
            if (fixedY == null) inp.positionPrior?.y?.let { cost += abs(y / H - it) * 0.055f }
            if (requested == null) cost += (largest - s) / largest.coerceAtLeast(0.01f) * 0.45f
            if (!depth && comparison != null) {
                val row = ((y - top) / (dockTop - glanceRoom - top).coerceAtLeast(1f) * 4.5f).toInt().coerceIn(0, 2)
                val col = (((x + w / 2f) / W) * 3f).toInt().coerceIn(0, 2)
                val i = row * 3 + col
                val incumbent = comparison[i]
                if (incumbent == null || cost - 0.11f * s < incumbent.cost - 0.11f * incumbent.s)
                    comparison[i] = Cand(cost, x, y, s, depth)
            }
            val candidates = shortlist[2 * rung + if (depth) 1 else 0]
            if (candidates.size == 7 && cost >= candidates.last().cost) return
            val at = candidates.indexOfFirst { it.cost > cost }.let { if (it < 0) candidates.size else it }
            candidates.add(at, Cand(cost, x, y, s, depth))
            if (candidates.size > 7) candidates.removeAt(candidates.lastIndex)
        }
        for ((rung, s) in scales.withIndex()) {
            val w = size.w * s * fitScale; val h = size.h * s * fitScale
            val xs = if (anchor != null) listOf(anchor.x(W, w, margin))
                else if (fixedX != null) listOf(margin + fixedX * (W - 2 * margin - w).coerceAtLeast(0f))
                else (0..24).map { margin + it / 24f * (W - 2 * margin - w).coerceAtLeast(0f) }
            val ys = if (anchor != null) listOf(anchor.y(H, h, top, dockTop - glanceRoom))
                else if (fixedY != null) listOf((fixedY * H).coerceIn(top, (dockTop - glanceRoom - h).coerceAtLeast(top)))
                else { val lo = top; val hi = (dockTop - glanceRoom - h).coerceAtLeast(lo); (0..40).map { lo + it / 40f * (hi - lo) } }
            for (x in xs) for (y in ys) {
                consider(x, y, s, rung, false)
                if (canDepth) consider(x, y, s, rung, true)
            }
        }
        val glyphs = DigitAtlas.planningGlyphs(inp.context, face.font(inp.mode))
        val finalists = (shortlist.flatMap { it } + comparison.orEmpty().filterNotNull())
            .distinctBy { listOf(it.x, it.y, it.s, it.depth) }.mapNotNull { c ->
            val read = glyphRead(inp, glyphs, c.x, c.y, size.w * c.s * fitScale,
                size.h * c.s * fitScale, c.depth, face.stacked(inp.mode), face == ClockFace.Board)
            if (read == null && c.depth) null else Triple(c, c.cost * 0.58f + (read?.cost ?: 0f) +
                planeCost(inp, c.x, c.y, size.w * c.s * fitScale, size.h * c.s * fitScale), read?.ink)
        }
        val samples = if (inp.anchorUsesDepth) finalists.filter { it.first.depth }.ifEmpty { finalists } else finalists
        val best = samples.minByOrNull { it.second }
        val b = best?.first ?: shortlist[0].first()
        val w = size.w * b.s * fitScale; val h = size.h * b.s * fitScale

        // Split composition uses independent occlusion and ink for each half.
        val splitFace = face.supportsSplit
        val split = if (splitFace && (inp.tweak.split == true || (hasSubject && inp.mode != ClockMode.Subtle)) && fixedX == null && fixedY == null &&
            inp.tweak.split != false && (inp.splitAuto || inp.tweak.split == true))
            planSplit(inp, face, glyphs, geometry, canDepth, best?.second ?: b.cost, force = inp.tweak.split == true)
        else null
        val ink = localInk(inp, best?.third ?: inkFor(inp, b.x, b.y, w, h, b.depth), b.x, b.y, w, h, b.depth)
        fun xBias(c: Cand): Float {
            val freedom = W - 2 * margin - size.w * c.s * fitScale
            return if (freedom < 1f) 0.5f else ((c.x - margin) / freedom).coerceIn(0f, 1f)
        }
        val alternatives = if (comparison == null) emptyList() else buildList {
            val placed = mutableListOf(b)
            for ((c, quality, _) in finalists.sortedBy { it.second - it.first.s * 0.05f }) {
                if (c.depth || quality > (best?.second ?: b.cost) + 0.24f) continue
                val center = c.x + size.w * c.s * fitScale / 2f
                val distant = placed.all { other ->
                    val centerOther = other.x + size.w * other.s * fitScale / 2f
                    abs(center - centerOther) >= W * 0.12f || abs(c.y - other.y) >= H * 0.105f
                }
                if (!distant) continue
                placed += c
                add(ClockAlternative(xBias(c), c.y / H, c.s))
                if (this.size == 2) break
            }
        }
        return ClockPlacement(
            y = b.y / H, x = fixedX ?: xBias(b), depth = b.depth && split == null, scale = b.s * fitScale,
            backdropLuma = null, split = split, ink = ink, rawScale = b.s, alternatives = alternatives,
            surface = geometry?.takeIf { inp.perspectiveAllowed }?.let { g ->
                if (anchor != null) g.region((anchor.u - .09f).coerceIn(0f, .82f), (anchor.v - .075f).coerceIn(0f, .85f), .18f, .15f).surface
                else g.region(b.x / W, b.y / H, w / W, h / H).surface
            }?.takeIf { split == null },
        )
    }

    private fun planSplit(inp: Input, face: ClockFace, glyphs: List<FloatArray>, geometry: ClockDepthGeometry?, canDepth: Boolean, wholeCost: Float, force: Boolean): SplitPlan? {
        val W = inp.screenW; val H = inp.screenH
        val margin = 22f * inp.dp
        val top = max(inp.safeTopPx, H * 0.05f); val bottom = H * 0.80f - max(H * 0.085f, inp.reserveBottomRowPx)
        val part = measurePart(inp, face)
        data class P(val x: Float, val y: Float, val s: Float, val w: Float, val h: Float, val cost: Float, val edgeCost: Float, val behind: Boolean = false, val ink: InkPlan? = null)
        val cands = ArrayList<P>()
        val fixedScale = inp.tweak.scale.takeIf { inp.tweak.manualScale || abs(it - 1f) > 0.01f }
        val splitFit = min((W - 2 * margin) / part.w, (bottom - top) / (part.h * 2.1f))
        if (splitFit <= 0f) return null
        for (s in ClockFit.rungs(splitFit, 1.25f, fixedScale)) {
            val w = part.w * s; val h = part.h * s
            if (w > W - 2 * margin || h > bottom - top) continue
            for (ix in 0..16) for (iy in 0..36) {
                val x = margin + ix / 16f * (W - 2 * margin - w); val y = top + iy / 36f * (bottom - top - h)
                val st = stats(inp, x, y, w, h, ignoreSubject = false)
                val depthRegion = geometry?.region(x / W, y / H, w / W, h / H)
                val cost = st.legib + (if (inp.protectDepthSubject) depthRegion?.openCost ?: 0f else 0f) + st.subj * 0.8f + (1.25f - s) * 0.22f
                cands += P(x, y, s, w, h, cost, cost + depthCost(st) - st.subj * 0.8f)
            }
        }
        // The best few spots in every region of the screen, so both sides of the subject are in the running.
        val good = cands.groupBy { ((it.x + it.w / 2) / W * 4).toInt() * 10 + ((it.y + it.h / 2) / H * 6).toInt() }
            .values.flatMap { g ->
                val open = g.sortedBy { it.cost }.take(5)
                val edges = if (canDepth) g.sortedBy { it.edgeCost }.take(4) else emptyList()
                (open + edges).distinct().mapNotNull { p ->
                    val front = glyphRead(inp, glyphs, p.x, p.y, p.w, p.h, false, null) ?: return@mapNotNull null
                    val behind = if (canDepth) glyphRead(inp, glyphs, p.x, p.y, p.w, p.h, true, null) else null
                    val useBehind = behind != null && behind.cost < front.cost - 0.035f
                    val winner = if (useBehind) behind!! else front
                    p.copy(cost = p.cost * 0.28f + winner.cost * 0.62f, behind = useBehind, ink = winner.ink)
                }.sortedBy { it.cost }.take(6)
            }
        val sub = inp.profile.subjectFine
        /** How surely the subject stands between two parts: the strongest subject cell the line between them crosses. */
        fun between(a: P, b: P): Float {
            if (geometry != null) return geometry.divider((a.x + a.w / 2) / W, (a.y + a.h / 2) / H,
                (b.x + b.w / 2) / W, (b.y + b.h / 2) / H)
            if (sub.size != C * R) return 0f
            var t = 0f
            for (i in 1..15) {
                val f = i / 16f
                val x = (a.x + a.w / 2) + ((b.x + b.w / 2) - (a.x + a.w / 2)) * f
                val y = (a.y + a.h / 2) + ((b.y + b.h / 2) - (a.y + a.h / 2)) * f
                val k = ((y / H * R).toInt().coerceIn(0, R - 1)) * C + (x / W * C).toInt().coerceIn(0, C - 1)
                t = max(t, sub[k])
            }
            return t
        }
        var bestCost = Float.MAX_VALUE; var bestPair: Pair<P, P>? = null
        val gap = H * 0.015f
        for (hh in good) for (mm in good) {
            if (hh === mm || abs(hh.s - mm.s) > 0.2f) continue
            // Anywhere, as long as the time still reads in order: minutes lower than the hours (in any
            // column: straight below, or across the subject diagonally), or to their right on the same row.
            val belowOk = mm.y >= hh.y + hh.h + gap && (inp.splitAnywhere || abs((hh.x + hh.w / 2) - (mm.x + mm.w / 2)) < W * 0.3f)
            val flankOk = abs(hh.y - mm.y) < hh.h * 0.5f && hh.x + hh.w + gap <= mm.x
            if (!belowOk && !flankOk) continue
            val btw = between(hh, mm)
            if (btw < 0.5f && !force) continue
            val dist = sqrt(((hh.x + hh.w / 2 - mm.x - mm.w / 2) / W).pow(2) + ((hh.y + hh.h / 2 - mm.y - mm.h / 2) / H).pow(2))
            // Far apart reads less easily; a diagonal reads a little less easily than straight or level.
            val diagonal = if (belowOk && abs((hh.x + hh.w / 2) - (mm.x + mm.w / 2)) > W * 0.35f) 0.06f else 0f
            val cost = hh.cost + mm.cost + 0.13f - (if (hh.behind != mm.behind) 0.12f else 0f) + max(0f, dist - 0.5f) * 1.6f + diagonal - btw * 0.35f + (if (btw < 0.5f) 0.4f else 0f)
            if (cost < bestCost) { bestCost = cost; bestPair = hh to mm }
        }
        val (hh, mm) = bestPair ?: return null
        if (!force && bestCost > wholeCost - 0.08f) return null
        fun place(p: P) = PartAt(p.x / W, p.y / H, p.s, p.behind,
            p.ink?.let { localInk(inp, it, p.x, p.y, p.w, p.h, p.behind) })
        return SplitPlan(place(hh), place(mm))
    }

    /** A coherent local hue gets a restrained tint; mixed or gray regions stay neutral. */
    private fun localInk(inp: Input, ink: InkPlan, x: Float, y: Float, w: Float, h: Float, behind: Boolean): InkPlan {
        var vx = 0.0; var vy = 0.0; var weight = 0f; var count = 0
        val mask = inp.profile.subjectFine
        for (row in 0..4) for (col in 0..4) {
            val at = cell(inp, x + (col + 0.5f) * w / 5, y + (row + 0.5f) * h / 5)
            if (behind && mask.size == C * R && mask[at] > 0.6f) continue
            val sat = inp.maps.sat[at]
            val radians = Math.toRadians(inp.maps.hue[at].toDouble())
            vx += kotlin.math.cos(radians) * sat
            vy += kotlin.math.sin(radians) * sat
            weight += sat
            count++
        }
        val strength = sqrt(vx * vx + vy * vy)
        val chroma = weight / count.coerceAtLeast(1)
        if (chroma < 0.035f || strength < weight * 0.52) return ink
        val hue = ((Math.toDegrees(kotlin.math.atan2(vy, vx)) + 360.0) % 360.0).toFloat()
        return ink.copy(tintHue = hue, tintChroma = chroma.coerceAtMost(0.12f))
    }

    private fun inkFor(inp: Input, x: Float, y: Float, w: Float, h: Float, depth: Boolean): InkPlan {
        val st = stats(inp, x, y, w, h, ignoreSubject = !depth)
        return InkPlan(st.bestLight, ((3.6f - st.bestContrast) / 2.4f).coerceIn(0f, 1f))
    }

    fun glanceInk(maps: SceneMaps, yTop: Float, align: Float): InkPlan {
        val r0 = (yTop * R).toInt().coerceIn(0, R - 1); val r1 = (r0 + 4).coerceAtMost(R - 1)
        val c0 = when { align < 0.3f -> 1; align > 0.7f -> C / 3; else -> C / 6 }; val c1 = when { align < 0.3f -> C * 2 / 3; align > 0.7f -> C - 2; else -> C * 5 / 6 }
        val l = ArrayList<Float>(); var busy = 0f
        for (r in r0..r1) for (c in c0..c1) { l += maps.luma[r * C + c]; busy += maps.busy[r * C + c] }
        l.sort()
        val cLight = 1.05f / (l[(l.size * 0.85f).toInt().coerceAtMost(l.size - 1)] + 0.05f)
        val cDark = (l[(l.size * 0.15f).toInt()] + 0.05f) / 0.075f
        val best = max(cLight, cDark)
        return InkPlan(cLight >= cDark, (((4.5f - best) / 3f) + busy / l.size).coerceIn(0f, 1f))
    }
}
