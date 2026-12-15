package app.atmos.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Depth alone gives relative distance, not a semantic subject. Use it only for an isolated near island. */
class SpatialForeground(
    val box: Rect,
    val bitmap: Bitmap,
    val fine: FloatArray,
    val coarse: FloatArray,
) {
    val image = bitmap.asImageBitmap()
}

internal class NearIsland(
    private val map: SpatialMap, private val members: BooleanArray,
    val left: Int, val top: Int, val right: Int, val bottom: Int,
) {
    fun alpha(u: Float, v: Float): Float {
        val fx = u.coerceIn(0f, 1f) * (map.width - 1)
        val fy = v.coerceIn(0f, 1f) * (map.height - 1)
        val x = fx.toInt(); val y = fy.toInt()
        val rx = (x + 1).coerceAtMost(map.width - 1); val by = (y + 1).coerceAtMost(map.height - 1)
        fun at(ix: Int, iy: Int) = if (members[iy * map.width + ix]) 1f else 0f
        val dx = fx - x; val dy = fy - y
        val upper = at(x, y) * (1f - dx) + at(rx, y) * dx
        val lower = at(x, by) * (1f - dx) + at(rx, by) * dx
        val a = (upper * (1f - dy) + lower * dy).coerceIn(0f, 1f)
        return a * a * (3f - 2f * a)
    }
}

internal fun reliableNearIsland(map: SpatialMap): NearIsland? {
    val w = map.width; val h = map.height
    val seen = BooleanArray(w * h)
    val queue = IntArray(w * h)
    val minSize = (w * h * 0.035f).roundToInt().coerceAtLeast(16)
    val maxSize = (w * h * 0.32f).roundToInt()
    var best: NearIsland? = null; var bestN = 0
    fun d(i: Int) = map.proximity[i].toInt() and 255

    for (origin in queue.indices) {
        if (seen[origin] || d(origin) < 190) continue
        var read = 0; var n = 1
        queue[0] = origin; seen[origin] = true
        var minX = w; var minY = h; var maxX = 0; var maxY = 0
        var veryNear = 0; var edges = 0; var farEdges = 0; var bottomTouch = 0
        while (read < n) {
            val i = queue[read++]
            val x = i % w; val y = i / w
            minX = minOf(minX, x); minY = minOf(minY, y)
            maxX = maxOf(maxX, x); maxY = maxOf(maxY, y)
            if (d(i) >= 217) veryNear++
            if (y == h - 1) bottomTouch++
            fun edge(j: Int, xx: Int, yy: Int) {
                if (d(j) >= 190) {
                    if (!seen[j]) { seen[j] = true; queue[n++] = j }
                } else {
                    edges++
                    val bx = xx.coerceIn(0, w - 1)
                    val by = yy.coerceIn(0, h - 1)
                    if (d(by * w + bx) <= 141) farEdges++
                }
            }
            // Inspect slightly beyond the feathered contour. A smooth, endless depth gradient
            // does not have enough contrast here and will not be mistaken for an object.
            val step = (minOf(w, h) / 45).coerceAtLeast(2)
            if (x > 0) edge(i - 1, x - step, y)
            if (x < w - 1) edge(i + 1, x + step, y)
            if (y > 0) edge(i - w, x, y - step)
            if (y < h - 1) edge(i + w, x, y + step)
        }
        val bw = maxX - minX + 1; val bh = maxY - minY + 1
        if (n !in minSize..maxSize || n <= bestN || minX <= 1 || maxX >= w - 2 || minY <= 1 ||
            bw < w * 0.12f || bh < h * 0.12f || bottomTouch > w * 0.3f ||
            veryNear < n * 0.47f || edges == 0 || farEdges < edges * 0.52f ||
            n < bw * bh * 0.36f) continue
        val members = BooleanArray(w * h)
        for (i in 0 until n) members[queue[i]] = true
        bestN = n
        best = NearIsland(map, members, minX, minY, maxX, maxY)
    }
    return best
}

internal fun spatialForeground(crop: Bitmap, map: SpatialMap): SpatialForeground? {
    val near = reliableNearIsland(map) ?: return null
    val w = crop.width; val h = crop.height
    val box = Rect(
        floor((near.left - 1f) * w / (map.width - 1)).toInt().coerceIn(0, w - 1),
        floor((near.top - 1f) * h / (map.height - 1)).toInt().coerceIn(0, h - 1),
        ceil((near.right + 1f) * w / (map.width - 1)).toInt().coerceIn(1, w),
        ceil((near.bottom + 1f) * h / (map.height - 1)).toInt().coerceIn(1, h),
    )
    // Limit the additional texture footprint. Only needed when the user selects a model-only mask.
    val ratio = sqrt(800_000f / (box.width() * box.height())).coerceAtMost(1f)
    val cw = (box.width() * ratio).roundToInt().coerceAtLeast(1)
    val ch = (box.height() * ratio).roundToInt().coerceAtLeast(1)
    val cutout = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
    Canvas(cutout).drawBitmap(crop, box, Rect(0, 0, cw, ch), Paint(Paint.FILTER_BITMAP_FLAG))
    val row = IntArray(cw)
    for (y in 0 until ch) {
        cutout.getPixels(row, 0, cw, 0, y, cw, 1)
        for (x in 0 until cw) {
            val u = (box.left + (x + 0.5f) * box.width() / cw) / w
            val v = (box.top + (y + 0.5f) * box.height() / ch) / h
            row[x] = (row[x] and 0x00ffffff) or ((near.alpha(u, v) * 255f).roundToInt() shl 24)
        }
        cutout.setPixels(row, 0, cw, 0, y, cw, 1)
    }
    fun grid(cols: Int, rows: Int) = FloatArray(cols * rows) { i ->
        var total = 0f
        for (y in 0..2) for (x in 0..2)
            total += near.alpha((i % cols + (x + 0.5f) / 3f) / cols, (i / cols + (y + 0.5f) / 3f) / rows)
        total / 9f
    }
    return SpatialForeground(box, cutout, grid(SceneProfile.FINE_COLS, SceneProfile.FINE_ROWS), grid(SceneProfile.COLS, SceneProfile.ROWS))
}
