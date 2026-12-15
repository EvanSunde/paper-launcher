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
data class PartAt(val x: Float, val y: Float, val scale: Float)

/** Hours and minutes placed apart, around the subject. */
@Immutable
data class SplitPlan(val hours: PartAt, val minutes: PartAt)

/** Light or dark ink, decided from the actual pixels behind the text, and how much halo it needs. */
@Immutable
data class InkPlan(val light: Boolean, val halo: Float)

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
    )

    private const val C = SceneMaps.C
    private const val R = SceneMaps.R

    // ------------------------------------------------------------------------------------ auto face

    /**
     * The face that fits this picture, judged from the picture itself first (a real waterline, a real
     * road, a dark scene with bright coloured lights, a calm open sky, a big subject) and from the
     * image labels second.
     */
    fun autoFace(p: SceneProfile, mode: ClockMode, read: SceneRead?, maps: SceneMaps): ClockFace {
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
        val (w, cap) = DigitAtlas.measure(inp.context, face.font(inp.mode), px, if (stacked) "00" else "00:00")
        val gap = cap * (if (face == ClockFace.Monolith) 0.16f else 0.10f)
        return when (face) {
            ClockFace.Board -> { val tw = w / (if (stacked) 2f else 4.4f) * 1.18f; Size(tw * 4.6f, cap * 1.5f * (if (stacked) 2f else 1f)) }
            else -> Size(w, if (stacked) cap * 2 + gap else cap)
        }
    }

    private fun measurePart(inp: Input, face: ClockFace): Size {
        val px = face.sizeSp(inp.mode) * inp.spPx * (if (inp.mode == ClockMode.Balanced) 1.25f else 1f)
        val (w, cap) = DigitAtlas.measure(inp.context, face.font(inp.mode), px, "00")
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
        st.subj < 0.04f -> 0.22f                                        // depth on, but nothing to step in front
        st.worstStrip > 0.7f -> (st.worstStrip - 0.7f) * 5f + 0.35f     // a digit would vanish behind it
        st.subj > 0.38f -> (st.subj - 0.38f) * 4f + 0.1f
        else -> -0.38f - st.subj * 0.3f                                  // tucked partly behind: the look
    }

    // ------------------------------------------------------------------------------------ plan

    fun plan(inp: Input): ClockPlacement {
        val W = inp.screenW; val H = inp.screenH
        val margin = 26f * inp.dp
        val top = H * 0.05f
        val glanceRoom = H * 0.085f
        val dockTop = H * 0.80f
        val face = inp.face
        val size = measureWhole(inp, face)
        val fitScale = ((W - 2 * margin) / size.w).coerceAtMost(1f)
        val hasSubject = inp.profile.subjectBox != null && inp.profile.subjectFine.size == C * R
        val depthFace = face != ClockFace.Window && face != ClockFace.Water && face != ClockFace.Lane
        val canDepth = inp.depthAllowed && hasSubject && depthFace && inp.tweak.depth != false
        val fixedX = inp.tweak.xBias; val fixedY = inp.tweak.y
        val userScale = inp.tweak.scale.takeIf { abs(it - 1f) > 0.01f }
        val scales = if (userScale != null) listOf(userScale) else listOf(1f, 0.88f, 0.76f)

        class Cand(val cost: Float, val x: Float, val y: Float, val s: Float, val depth: Boolean, val st: Stats)
        var best: Cand? = null
        fun consider(x: Float, y: Float, s: Float, depth: Boolean) {
            val w = size.w * s * fitScale; val h = size.h * s * fitScale
            val st = stats(inp, x, y, w, h, ignoreSubject = !depth)
            var cost = st.legib
            cost += if (depth) depthCost(st) else st.subj * 4f
            if (fixedY == null) cost += abs(y / H - 0.1f) * (if (inp.mode == ClockMode.Expressive) 0.18f else 0.3f)
            val bias = if (W - 2 * margin - w < 1f) 0.5f else ((x - margin) / (W - 2 * margin - w)).coerceIn(0f, 1f)
            if (fixedX == null) cost += when { bias < 0.02f -> 0f; abs(bias - 0.5f) < 0.02f -> 0.015f; bias > 0.98f -> 0.03f; else -> 0.05f }
            if (userScale == null) cost += (1f - s) * 0.45f
            if (best == null || cost < best!!.cost) best = Cand(cost, x, y, s, depth, st)
        }
        for (s in scales) {
            val w = size.w * s * fitScale; val h = size.h * s * fitScale
            val xs = if (fixedX != null) listOf(margin + fixedX * (W - 2 * margin - w).coerceAtLeast(0f))
                else (0..24).map { margin + it / 24f * (W - 2 * margin - w).coerceAtLeast(0f) }
            val ys = if (fixedY != null) listOf(fixedY * H)
                else { val lo = top; val hi = (dockTop - glanceRoom - h).coerceAtLeast(lo); (0..40).map { lo + it / 40f * (hi - lo) } }
            for (x in xs) for (y in ys) {
                consider(x, y, s, false)
                if (canDepth) consider(x, y, s, true)
            }
        }
        val b = best!!
        val w = size.w * b.s * fitScale; val h = size.h * b.s * fitScale

        // Split: hours and minutes on either side of the subject (above and below it, or left and right),
        // each sized to its own free space. Only when the subject really stands between them, and only
        // when that reads better than the clock in one piece.
        val splitFace = face in setOf(ClockFace.Poster, ClockFace.Monolith, ClockFace.Glass, ClockFace.Outline, ClockFace.Neon, ClockFace.Cloud, ClockFace.Window)
        var split: SplitPlan? = null
        if (splitFace && hasSubject && inp.mode != ClockMode.Subtle && fixedX == null && fixedY == null && inp.tweak.split != false && (inp.splitAuto || inp.tweak.split == true)) {
            split = planSplit(inp, face, b.cost, force = inp.tweak.split == true)
        }
        val inkRect = if (split == null) floatArrayOf(b.x, b.y, w, h) else floatArrayOf(0f, 0f, 0f, 0f)
        val ink = if (split == null) inkFor(inp, inkRect[0], inkRect[1], inkRect[2], inkRect[3], b.depth)
            else inkFor(inp, split.hours, face, split.minutes)
        val bias = if (W - 2 * margin - w < 1f) 0.5f else ((b.x - margin) / (W - 2 * margin - w)).coerceIn(0f, 1f)
        return ClockPlacement(
            y = b.y / H, x = fixedX ?: bias, depth = b.depth && split == null, scale = b.s * fitScale,
            backdropLuma = null, split = split, ink = ink,
        )
    }

    private fun planSplit(inp: Input, face: ClockFace, wholeCost: Float, force: Boolean): SplitPlan? {
        val W = inp.screenW; val H = inp.screenH
        val margin = 22f * inp.dp
        val top = H * 0.05f; val bottom = H * 0.80f - H * 0.085f
        val part = measurePart(inp, face)
        class P(val x: Float, val y: Float, val s: Float, val w: Float, val h: Float, val cost: Float)
        val cands = ArrayList<P>()
        for (s in listOf(1.15f, 1f, 0.85f, 0.7f)) {
            val w = part.w * s; val h = part.h * s
            if (w > W - 2 * margin) continue
            for (ix in 0..16) for (iy in 0..36) {
                val x = margin + ix / 16f * (W - 2 * margin - w); val y = top + iy / 36f * (bottom - top - h)
                val st = stats(inp, x, y, w, h, ignoreSubject = false)
                val cost = st.legib + st.subj * 5f + (1.15f - s) * 0.25f
                cands += P(x, y, s, w, h, cost)
            }
        }
        // The best few spots in every region of the screen, so both sides of the subject are in the running.
        val good = cands.groupBy { ((it.x + it.w / 2) / W * 4).toInt() * 10 + ((it.y + it.h / 2) / H * 6).toInt() }
            .values.flatMap { g -> g.sortedBy { it.cost }.take(10) }
        val sub = inp.profile.subjectFine
        /** How surely the subject stands between two parts: the strongest subject cell the line between them crosses. */
        fun between(a: P, b: P): Float {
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
            val cost = hh.cost + mm.cost + 0.2f + max(0f, dist - 0.5f) * 1.6f + diagonal - btw * 0.35f + (if (btw < 0.5f) 0.4f else 0f)
            if (cost < bestCost) { bestCost = cost; bestPair = hh to mm }
        }
        val (hh, mm) = bestPair ?: return null
        if (!force && bestCost > wholeCost - 0.08f) return null
        return SplitPlan(PartAt(hh.x / W, hh.y / H, hh.s), PartAt(mm.x / W, mm.y / H, mm.s))
    }

    private fun inkFor(inp: Input, x: Float, y: Float, w: Float, h: Float, depth: Boolean): InkPlan {
        val st = stats(inp, x, y, w, h, ignoreSubject = !depth)
        return InkPlan(st.bestLight, ((3.6f - st.bestContrast) / 2.4f).coerceIn(0f, 1f))
    }

    private fun inkFor(inp: Input, hours: PartAt, face: ClockFace, minutes: PartAt): InkPlan {
        val part = measurePart(inp, face)
        val a = stats(inp, hours.x * inp.screenW, hours.y * inp.screenH, part.w * hours.scale, part.h * hours.scale, false)
        val b = stats(inp, minutes.x * inp.screenW, minutes.y * inp.screenH, part.w * minutes.scale, part.h * minutes.scale, false)
        // One ink for both parts: the side that is better in the worse of the two places.
        val light = if (a.bestLight == b.bestLight) a.bestLight else (min(a.bestContrast, b.bestContrast) == a.bestContrast) == a.bestLight
        return InkPlan(light, ((3.6f - min(a.bestContrast, b.bestContrast)) / 2.4f).coerceIn(0f, 1f))
    }

    /** Ink for the glance line, read from just under the clock. */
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
