package app.atmos.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import app.atmos.data.ClockLayer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Manual planes use ordered, overlapping bands: Near hides less of the clock than Middle or Far. */
internal fun depthPlaneAlpha(proximity: Float, threshold: Float): Float {
    val t = ((proximity - threshold + 0.035f) / 0.10f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal suspend fun buildClockPlane(photo: Bitmap, depth: SpatialMap, layer: ClockLayer): SpatialForeground? =
    layer.threshold?.let { buildClockPlane(photo, depth, it) }

internal suspend fun buildClockPlane(photo: Bitmap, depth: SpatialMap, threshold: Float): SpatialForeground? {
    val box = Rect(0, 0, photo.width, photo.height)
    // This texture is rebuilt from the compressed cached map when the user selects a plane. There
    // is no second model pass and no full-resolution bitmap allocation on the UI thread.
    val scale = sqrt(1_024_000f / (box.width().toFloat() * box.height())).coerceAtMost(1f)
    val w = (box.width() * scale).roundToInt().coerceAtLeast(1)
    val h = (box.height() * scale).roundToInt().coerceAtLeast(1)
    val maskPixels = IntArray(depth.width * depth.height)
    for (i in maskPixels.indices) {
        if (i % 4096 == 0) currentCoroutineContext().ensureActive()
        val level = (depth.proximity[i].toInt() and 255) / 255f
        maskPixels[i] = ((depthPlaneAlpha(level, threshold) * 255f).roundToInt() shl 24) or 0x00ffffff
    }
    if (maskPixels.none { it ushr 24 > 15 }) return null
    val size = Rect(0, 0, w, h)
    val matte = Bitmap.createBitmap(maskPixels, depth.width, depth.height, Bitmap.Config.ARGB_8888)
    val cut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    try {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val canvas = Canvas(cut)
        canvas.drawBitmap(photo, box, size, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        canvas.drawBitmap(matte, null, size, paint)
    } finally { matte.recycle() }

    fun grid(cols: Int, rows: Int) = FloatArray(cols * rows) { i ->
        var sum = 0f
        for (y in 0..2) for (x in 0..2) {
            val u = (i % cols + (x + 0.5f) / 3f) / cols
            val v = (i / cols + (y + 0.5f) / 3f) / rows
            sum += depthPlaneAlpha(depth.near(u, v), threshold)
        }
        sum / 9f
    }

    return SpatialForeground(box, cut, grid(SceneProfile.FINE_COLS, SceneProfile.FINE_ROWS), grid(SceneProfile.COLS, SceneProfile.ROWS))
}

/** An actual selected layer stays selected; only its covering strength yields to the clock. */
internal fun manualOcclusionOpacity(
    fine: FloatArray, left: Float, top: Float, right: Float, bottom: Float,
): Float {
    val cols = SceneProfile.FINE_COLS
    val rows = SceneProfile.FINE_ROWS
    if (fine.size != cols * rows || right <= left || bottom <= top) return 0.40f
    var worst = 0f
    // Four columns by two rows approximate the vulnerable areas of different clock faces. Inspect
    // each block rather than only the whole clock, so a single digit disappearing still counts.
    for (row in 0..1) for (col in 0..3) {
        var covered = 0f
        for (y in 0..2) for (x in 0..2) {
            val u = left + (col + (x + 0.5f) / 3f) * (right - left) / 4f
            val v = top + (row + (y + 0.5f) / 3f) * (bottom - top) / 2f
            val cx = floor(u * cols).toInt().coerceIn(0, cols - 1)
            val cy = floor(v * rows).toInt().coerceIn(0, rows - 1)
            covered += fine[cy * cols + cx].coerceIn(0f, 1f)
        }
        worst = maxOf(worst, covered / 9f)
    }
    val risk = ((worst - 0.21f) / 0.68f).coerceIn(0f, 1f)
    return 1f - 0.73f * risk * risk * (3f - 2f * risk)
}
