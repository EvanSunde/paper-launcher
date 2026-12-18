package app.atmos.ui.clock

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * What the water and road faces need to know about the picture, read from a small copy of it (about
 * 54 px wide, a few milliseconds):
 *
 * - **horizon**: the strongest straight, level colour change across the whole width (sea meets sky,
 *   road meets the land beyond), as a fraction of height; null when there isn't a clear one.
 * - **waterBottom**: the next level change below the horizon (water meets the beach), if any.
 * - **water / above**: the average colours just below and just above the horizon.
 * - **road**: the surface under the bottom-centre of the picture, followed upward row by row: where its
 *   middle is at each height, how fast it narrows (perspective) and which way it leans.
 */
/** What a region of the picture looks like: mean luminance, its most vivid colour and mean chroma (0..1). */
@Immutable
data class ClockTone(val luma: Float, val vivid: Color, val chroma: Float)

@Immutable
class SceneRead(
    val horizon: Float?,
    val waterBottom: Float?,
    val water: Color,
    val above: Color,
    val road: Road?,
    /** The small copy itself (0xAARRGGBB, [toneWidth] wide), for the tone behind the clock; null when not kept. */
    private val tones: IntArray? = null,
    private val toneWidth: Int = 0,
) {
    /**
     * Mean luminance (0..1) and the most vivid colour of a region given as fractions of the picture, from
     * the small copy (a few hundred pixels at most). Null when the copy was not kept.
     */
    fun toneIn(left: Float, top: Float, right: Float, bottom: Float): ClockTone? {
        val px = tones ?: return null
        val w = toneWidth.takeIf { it > 0 } ?: return null
        val h = px.size / w
        if (h <= 0 || !left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite()) return null
        val x0 = (left * w).toInt().coerceIn(0, w - 1); val x1 = (right * w).toInt().coerceIn(x0 + 1, w)
        val y0 = (top * h).toInt().coerceIn(0, h - 1); val y1 = (bottom * h).toInt().coerceIn(y0 + 1, h)
        var lum = 0f; var n = 0
        var vr = 0f; var vg = 0f; var vb = 0f; var vw = 0f; var chroma = 0f
        for (y in y0 until y1) for (x in x0 until x1) {
            val c = px[y * w + x]
            val r = ((c shr 16) and 255) / 255f; val g = ((c shr 8) and 255) / 255f; val b = (c and 255) / 255f
            lum += 0.2126f * r + 0.7152f * g + 0.0722f * b; n++
            val ch = maxOf(r, g, b) - minOf(r, g, b)
            chroma += ch
            // Weighted toward the most colourful pixels: the tone a glow would pick up.
            val wt = ch * ch + 1e-4f
            vr += r * wt; vg += g * wt; vb += b * wt; vw += wt
        }
        if (n == 0) return null
        return ClockTone(lum / n, Color(vr / vw, vg / vw, vb / vw), chroma / n)
    }

    @Immutable
    class Road(
        /** Middle of the road (0..1 of width) at [atY] (0..1 of height): fit as a straight line. */
        val centerAt: (Float) -> Float,
        /** Road width (0..1 of width) at a given height. */
        val widthAt: (Float) -> Float,
        /** Where the road would narrow to nothing (0..1 of height). */
        val vanishY: Float,
        /** Sideways drift of the road's middle per unit of height (negative = leans right going up). */
        val lean: Float,
        val color: Color,
        /** Painted lines seen on the road are yellow (else white). */
        val yellowPaint: Boolean,
    )

    companion object {
        fun of(src: Bitmap): SceneRead {
            val w = 54
            val h = (w * src.height / src.width.coerceAtLeast(1)).coerceIn(40, 160)
            val small = Bitmap.createScaledBitmap(src, w, h, true)
            val px = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
            if (small !== src) small.recycle()
            fun r(i: Int) = ((px[i] shr 16) and 255) / 255f
            fun g(i: Int) = ((px[i] shr 8) and 255) / 255f
            fun b(i: Int) = (px[i] and 255) / 255f

            // Row means, and how much each row varies across its width.
            val mr = FloatArray(h); val mg = FloatArray(h); val mb = FloatArray(h)
            for (y in 0 until h) { var a = 0f; var c = 0f; var d = 0f; for (x in 0 until w) { val i = y * w + x; a += r(i); c += g(i); d += b(i) }; mr[y] = a / w; mg[y] = c / w; mb[y] = d / w }
            fun dist(y0: Int, y1: Int): Float { val dr = mr[y0] - mr[y1]; val dg = mg[y0] - mg[y1]; val db = mb[y0] - mb[y1]; return sqrt(dr * dr + dg * dg + db * db) }
            // A level edge: the 3 rows above differ from the 3 rows below, and the change is the same all
            // the way across (a tilted or partial edge is not a horizon).
            fun edge(y: Int): Float {
                if (y < 3 || y > h - 4) return 0f
                val diff = dist(y - 2, y + 1).coerceAtLeast(dist(y - 1, y + 2))
                var spread = 0f
                for (x in 0 until w step 3) {
                    val a = (y - 2) * w + x; val c = (y + 1) * w + x
                    val d = sqrt((r(a) - r(c)).let { it * it } + (g(a) - g(c)).let { it * it } + (b(a) - b(c)).let { it * it })
                    spread += abs(d - diff)
                }
                spread /= (w / 3)
                return diff - spread * 0.8f
            }
            // Every clear level edge (a local peak); the horizon is the highest strong one, so sky-meets-sea
            // wins over sea-meets-sand below it, which becomes the bottom of the water.
            val y0 = (h * 0.15f).toInt(); val y1 = (h * 0.85f).toInt()
            val es = FloatArray(h) { if (it in y0..y1) edge(it) else 0f }
            val peak = es.maxOrNull() ?: 0f
            val strong = (y0..y1).filter { y -> es[y] > maxOf(0.08f, peak * 0.3f) && es[y] >= es.getOrElse(y - 1) { 0f } && es[y] >= es.getOrElse(y + 1) { 0f } }
            val best = strong.firstOrNull() ?: -1
            val horizon = if (best >= 0) best / h.toFloat() else null
            val bottom: Float? = strong.firstOrNull { it > best + h * 0.05f }?.let { it / h.toFloat() }
            fun meanRows(y0: Int, y1: Int): Color {
                val a = y0.coerceIn(0, h - 1); val c = y1.coerceIn(a + 1, h)
                var rr = 0f; var gg = 0f; var bb = 0f
                for (y in a until c) { rr += mr[y]; gg += mg[y]; bb += mb[y] }
                val n = (c - a).toFloat(); return Color(rr / n, gg / n, bb / n)
            }
            val water = if (best >= 0) meanRows(best + 2, ((bottom ?: 1f) * h).toInt().coerceAtMost(best + h / 4)) else meanRows(h / 3, h * 2 / 3)
            val above = if (best >= 0) meanRows(best - h / 6, best - 1) else meanRows(0, h / 4)
            return SceneRead(horizon, bottom, water, above, road(px, w, h), px, w)
        }

        /** Follows the surface under the bottom-centre upward and fits its middle and width to lines. */
        private fun road(px: IntArray, w: Int, h: Int): Road? {
            fun rgb(i: Int) = floatArrayOf(((px[i] shr 16) and 255) / 255f, ((px[i] shr 8) and 255) / 255f, (px[i] and 255) / 255f)
            // Reference: the median-ish colour of the bottom-centre block.
            val ref = FloatArray(3); var n = 0
            for (y in h - 6 until h - 1) for (x in w / 2 - 4..w / 2 + 4) { val c = rgb(y * w + x); for (k in 0..2) ref[k] += c[k]; n++ }
            for (k in 0..2) ref[k] /= n
            fun near(i: Int): Boolean { val c = rgb(i); val d = sqrt((c[0] - ref[0]).let { it * it } + (c[1] - ref[1]).let { it * it } + (c[2] - ref[2]).let { it * it }); return d < 0.16f }
            fun yellow(i: Int): Boolean { val c = rgb(i); return c[0] > 0.6f && c[1] > 0.5f && c[2] < 0.35f && c[0] - c[2] > 0.35f }
            val ys = ArrayList<Float>(); val cs = ArrayList<Float>(); val ws = ArrayList<Float>()
            var cx = w / 2; var yellowSeen = 0; var whiteSeen = 0
            for (y in h - 2 downTo h / 5) {
                if (!near(y * w + cx)) {
                    // Painted lines interrupt the surface: look a little to each side before giving up.
                    val alt = (1..4).flatMap { listOf(cx - it, cx + it) }.firstOrNull { it in 0 until w && near(y * w + it) } ?: break
                    cx = alt
                }
                var l = cx; var gap = 0
                while (l > 0 && gap <= 2) { l--; if (near(y * w + l)) gap = 0 else { gap++; if (yellow(y * w + l)) yellowSeen++ else if (rgb(y * w + l).all { it > 0.8f }) whiteSeen++ } }
                var r = cx; gap = 0
                while (r < w - 1 && gap <= 2) { r++; if (near(y * w + r)) gap = 0 else { gap++; if (yellow(y * w + r)) yellowSeen++ else if (rgb(y * w + r).all { it > 0.8f }) whiteSeen++ } }
                val width = (r - l).toFloat() / w
                if (width < 0.05f) break
                ys += y / h.toFloat(); cs += (l + r) / 2f / w; ws += width
                cx = ((l + r) / 2).coerceIn(1, w - 2)
            }
            if (ys.size < h / 6) return null
            fun fit(xs: List<Float>, vs: List<Float>): Pair<Float, Float> {
                val mx = xs.average().toFloat(); val mv = vs.average().toFloat()
                var num = 0f; var den = 0f
                for (i in xs.indices) { num += (xs[i] - mx) * (vs[i] - mv); den += (xs[i] - mx) * (xs[i] - mx) }
                val slope = if (den < 1e-6f) 0f else num / den
                return slope to (mv - slope * mx)
            }
            val (cSlope, cOff) = fit(ys, cs)
            val (wSlope, wOff) = fit(ys, ws)
            // A road in perspective gets wider toward the bottom: width must grow with y.
            if (wSlope <= 0.05f) return null
            val vanish = (-wOff / wSlope).coerceIn(-0.5f, 1f)
            return Road(
                centerAt = { y -> (cSlope * y + cOff).coerceIn(0f, 1f) },
                widthAt = { y -> (wSlope * y + wOff).coerceIn(0f, 1.5f) },
                vanishY = vanish, lean = cSlope,
                color = Color(ref[0], ref[1], ref[2]),
                yellowPaint = yellowSeen > whiteSeen && yellowSeen > 3,
            )
        }
    }
}
