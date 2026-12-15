package app.atmos.ui.home

import androidx.compose.runtime.Immutable
import app.atmos.data.ClockAnchor
import app.atmos.data.ClockLayer
import app.atmos.data.ClockMode
import app.atmos.data.ClockTweak
import app.atmos.ui.clock.ClockFace
import app.atmos.ui.clock.SceneRead
import app.atmos.wallpaper.SceneProfile
import kotlin.math.abs

/** Where and how the clock sits on this wallpaper. */
@Immutable
data class ClockPlacement(
    /** Top of the clock as a fraction of screen height. */
    val y: Float,
    /** Horizontal position: 0 = against the left margin, 0.5 = centered, 1 = against the right margin. */
    val x: Float,
    /** Draw the wallpaper's subject above the digits. */
    val depth: Boolean,
    val scale: Float,
    /** Brightness of the wallpaper behind the clock (0..1), or null without a scene profile. */
    val backdropLuma: Float?,
    /** Hours and minutes placed apart (x, y, scale above are then unused). */
    val split: SplitPlan? = null,
    /** Ink read from the pixels behind the digits; null = from [backdropLuma]. */
    val ink: InkPlan? = null,
) {
    val hasOcclusion: Boolean get() = depth || split?.let { it.hours.behind || it.minutes.behind } == true

    /** Lines of a stacked clock and the glance below align the same way the clock sits. */
    val centered: Boolean get() = x in 0.3f..0.7f

    /** A hand-picked layer changes only stacking; it cannot move or scale either clock part. */
    fun withLayer(layer: ClockLayer, foregroundAvailable: Boolean): ClockPlacement {
        if (layer == ClockLayer.Auto) return this
        val behind = layer.hasForeground && foregroundAvailable
        val parts = split?.let { SplitPlan(it.hours.copy(behind = behind), it.minutes.copy(behind = behind)) }
        return copy(depth = behind && parts == null, split = parts)
    }
}

/**
 * Scores candidate clock positions on the scene profile's 6 x 12 grid. Busy areas cost. With depth on,
 * a partial overlap with the subject is *wanted* in every mode — that is the depth look — as long as no
 * digit loses more than about a third of itself. Faces have homes: Lane on the ground, Cloud in the sky.
 * A position the user dragged the clock to wins outright.
 */
object ClockLayout {
    private const val C = SceneProfile.COLS
    private const val R = SceneProfile.ROWS

    /** Clock footprint on the 6 x 12 grid at scale 1 (columns can be fractional). */
    private fun footprint(mode: ClockMode, face: ClockFace): Pair<Float, Int> = when (face) {
        ClockFace.Lane -> 5.2f to 2
        ClockFace.Board -> when (mode) { ClockMode.Subtle -> 2.8f to 1; ClockMode.Balanced -> 4.2f to 2; ClockMode.Expressive -> 3.2f to 3 }
        else -> when (mode) { ClockMode.Subtle -> 2.2f to 1; ClockMode.Balanced -> 3.4f to 2; ClockMode.Expressive -> 2.6f to 4 }
    }

    fun place(p: SceneProfile?, mode: ClockMode, tweak: ClockTweak, depthAllowed: Boolean, face: ClockFace = ClockFace.Poster, read: SceneRead? = null): ClockPlacement {
        val (w0, h) = footprint(mode, face)
        val w = (w0 * tweak.scale).coerceAtMost(C - 0.8f)
        // The scene decides where these faces live: water digits straddle the waterline (the top third
        // above it), road paint sits where the road is about as wide as the clock, on its middle.
        val hFrac = h * tweak.scale / R
        var sceneY: Float? = null; var sceneX: Float? = null
        // Room must stay for the glance line and chips above the dock.
        val maxY = (0.74f - hFrac * (if (face == ClockFace.Lane) 1.25f else 1f)).coerceAtLeast(0.08f)
        if (face == ClockFace.Water) read?.horizon?.let { hz ->
            val bottom = read.waterBottom ?: 1f
            sceneY = (hz - 0.3f * hFrac).coerceAtMost(bottom - hFrac).coerceAtLeast(hz - 0.75f * hFrac).coerceIn(0.05f, maxY)
        }
        if (face == ClockFace.Lane) read?.road?.let { road ->
            val target = w / C * 1.25f
            val lo = (road.vanishY + 0.06f).coerceAtLeast(0.3f)
            var bestY = -1f; var bestD = Float.MAX_VALUE
            var yy = lo; while (yy <= 0.86f) { val d = abs(road.widthAt(yy) - target); if (d < bestD) { bestD = d; bestY = yy }; yy += 0.01f }
            if (bestY > 0f) {
                sceneY = (bestY - hFrac * 0.7f).coerceIn(minOf(0.2f, maxY), maxY)
                val left = 0.4f; val right = (C - 0.4f - w).coerceAtLeast(left)
                val col = road.centerAt(bestY) * C - w / 2f
                sceneX = if (right - left < 0.01f) 0.5f else ((col - left) / (right - left)).coerceIn(0f, 1f)
            }
        }
        val tweak = tweak.copy(y = tweak.y ?: sceneY, x = tweak.xBias ?: sceneX)
        val preferredRow = when {
            tweak.anchor == ClockAnchor.Middle -> 3.6f
            tweak.anchor == ClockAnchor.Bottom -> 6.4f
            face == ClockFace.Lane -> 6.6f
            face == ClockFace.Water -> 6.0f
            else -> 0.6f
        }
        val (minRow, maxRow) = when (face) { ClockFace.Lane -> 5 to 8; ClockFace.Cloud -> 0 to 4; ClockFace.Water -> 3 to 8; else -> 0 to 7 }
        val left = 0.4f // the 26 dp side padding, in columns
        val right = (C - 0.4f - w).coerceAtLeast(left)
        fun colOf(bias: Float) = left + bias.coerceIn(0f, 1f) * (right - left)
        fun biasOf(col: Float) = if (right - left < 0.01f) 0.5f else ((col - left) / (right - left)).coerceIn(0f, 1f)
        val wide = face == ClockFace.Lane || face == ClockFace.Board
        val fixedX = tweak.xBias
        val fixedRow = tweak.y?.let { (it * R - 0.35f) }
        if (p == null || p.busyness.size != C * R) {
            val row = fixedRow ?: preferredRow
            return ClockPlacement(tweak.y ?: (row / R), fixedX ?: (if (wide) 0.5f else 0f), false, tweak.scale, null)
        }
        val hasSubject = p.subject.size == C * R && p.subjectBox != null
        val seekDepth = depthAllowed && hasSubject && tweak.depth != false
        val guard = if (mode == ClockMode.Subtle) 0.22f else 0.32f
        // Horizontal candidates: anywhere from the left margin to the right one, in quarter-column steps,
        // so the clock can sit beside, across or partly behind the subject wherever it stands.
        val xs = if (fixedX != null) listOf(colOf(fixedX)) else {
            val steps = ((right - left) / 0.25f).toInt().coerceAtLeast(0)
            (0..steps).map { left + it * 0.25f } + right
        }
        val rows = if (fixedRow != null) listOf(fixedRow.toInt().coerceIn(0, R - h)) else (minRow..(maxRow - h + 1).coerceAtLeast(minRow)).toList()
        var bestRow = rows.first(); var bestX = xs.first(); var bestCost = Float.MAX_VALUE
        for (row in rows) for (x in xs) {
            val busy = regionF(p.busyness, x, row, w, h)
            val subj = if (hasSubject) subjectIn(p, x, row, w, h) else 0f
            // Readability guard, per digit: no half of a line may lose more than [guard] to the subject.
            val lines = if (face.stacked(mode)) listOf(row to h / 2, row + h / 2 to h - h / 2) else listOf(row to h)
            val worstHalf = if (!hasSubject) 0f else lines.maxOf { (r, lh) ->
                maxOf(subjectIn(p, x, r, w / 2f, lh.coerceAtLeast(1)), subjectIn(p, x + w / 2f, r, w / 2f, lh.coerceAtLeast(1)))
            }
            val overlap = when {
                worstHalf > guard -> (worstHalf - guard) * 7f + 0.35f
                !seekDepth -> subj * 2.5f
                subj < 0.02f -> 0.14f          // depth possible but the clock sits in the open: a mild cost
                else -> -0.32f - subj * 0.4f   // tucked partly behind the subject: the look we want
            }
            val distance = abs(row + 0.5f - preferredRow) * (if (tweak.anchor != null || face == ClockFace.Lane || face == ClockFace.Water) 0.35f else 0.06f)
            // Resting spots are a little preferred over in-between ones: left, then centered, then right
            // (or centered first for the wide faces), so a calm wallpaper gets a calm, familiar layout.
            val b = biasOf(x)
            val home = if (wide) 0.5f else 0f
            val sideCost = if (fixedX != null) 0f else abs(b - home) * 0.05f + (if (abs(b - 0.5f) < 0.02f || b < 0.02f || b > 0.98f) 0f else 0.03f)
            val cost = busy * 1.1f + overlap + distance + sideCost
            if (cost < bestCost) { bestCost = cost; bestRow = row; bestX = x }
        }
        return ClockPlacement(
            y = tweak.y ?: ((bestRow + 0.35f) / R), x = fixedX ?: biasOf(bestX),
            depth = depthAllowed && hasSubject && tweak.depth != false,
            scale = tweak.scale.coerceIn(0.5f, 1.8f),
            backdropLuma = regionF(p.brightness, bestX, bestRow, w, h),
        )
    }

    /** Subject share inside a rect given in 6 x 12 grid units, read from the fine grid when available. */
    private fun subjectIn(p: SceneProfile, x: Float, row: Int, w: Float, h: Int): Float {
        val fc = SceneProfile.FINE_COLS; val fr = SceneProfile.FINE_ROWS
        if (p.subjectFine.size != fc * fr) return regionF(p.subject, x, row, w, h)
        val kx = fc.toFloat() / C; val ky = fr / R
        val x0 = x * kx; val x1 = (x + w) * kx
        var s = 0f; var n = 0f
        for (r in row * ky until ((row + h) * ky).coerceAtMost(fr)) for (c in 0 until fc) {
            val inside = (minOf(c + 1f, x1) - maxOf(c.toFloat(), x0)).coerceIn(0f, 1f)
            if (inside > 0f) { s += p.subjectFine[r * fc + c] * inside; n += inside }
        }
        return if (n == 0f) 0f else s / n
    }

    /** Like [region] but with fractional columns, weighting partly covered cells by how much is inside. */
    private fun regionF(grid: FloatArray, x: Float, row: Int, w: Float, h: Int): Float {
        var s = 0f; var n = 0f
        for (r in row until (row + h).coerceAtMost(R)) for (c in 0 until C) {
            val inside = (minOf(c + 1f, x + w) - maxOf(c.toFloat(), x)).coerceIn(0f, 1f)
            if (inside > 0f) { s += grid[r * C + c] * inside; n += inside }
        }
        return if (n == 0f) 0f else s / n
    }

    private fun region(grid: FloatArray, col: Int, row: Int, w: Int, h: Int): Float {
        var s = 0f; var n = 0
        for (r in row until (row + h).coerceAtMost(R)) for (c in col until (col + w).coerceAtMost(C)) { s += grid[r * C + c]; n++ }
        return if (n == 0) 0f else s / n
    }
}
