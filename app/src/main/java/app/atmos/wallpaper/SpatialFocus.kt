package app.atmos.wallpaper

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

enum class SpatialCamera(val label: String) { Layered("Layered"), Window("Window perspective") }

enum class FocusPlane(val label: String, val depth: Float) {
    Foreground("Foreground", 0.82f),
    Middle("Middle", 0.50f),
    Distance("Distance", 0.17f),

}

internal fun spatialFocusWeight(near: Float, plane: FocusPlane, strength: Float): Float {
    val separation = abs(near - plane.depth)
    val leave = ((separation - 0.11f) / 0.42f).coerceIn(0f, 1f)
    return (1f - leave * leave * (3f - 2f * leave)) * 0.91f * strength.coerceIn(0f, 1f)
}

/**
 * A single lightweight color plate for the drawer. Keep detail in the chosen band, and blend the
 * rest into the existing frosted texture. No new model run and no blur kernel while swiping.
 */
internal suspend fun buildSpatialFocusPlate(
    photo: Bitmap, frost: ImageBitmap, map: SpatialMap, plane: FocusPlane, strength: Float,
): Bitmap? {
    if (photo.isRecycled || photo.width < 2 || photo.height < 2 || strength <= 0.005f) return null
    val blurred = frost.asAndroidBitmap()
    if (blurred.isRecycled) return null
    val ratio = minOf(1f, 432f / photo.width, 860f / photo.height)
    val w = (photo.width * ratio).roundToInt().coerceAtLeast(2)
    val h = (photo.height * ratio).roundToInt().coerceAtLeast(2)
    val focused = Bitmap.createScaledBitmap(photo, w, h, true)
    val soft = Bitmap.createScaledBitmap(blurred, w, h, true)
    try {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rawRow = IntArray(w)
        val softRow = IntArray(w)
        val ctx = currentCoroutineContext()
        val dx = 1f / (w - 1)
        val dy = 1f / (h - 1)
        try {
            for (y in 0 until h) {
                ctx.ensureActive()
                focused.getPixels(rawRow, 0, w, 0, y, w, 1)
                soft.getPixels(softRow, 0, w, 0, y, w, 1)
                for (x in 0 until w) {
                    val near = map.near(x * dx, y * dy)
                    val weight = spatialFocusWeight(near, plane, strength)
                    softRow[x] = mixPhoto(softRow[x], rawRow[x], weight)
                }
                out.setPixels(softRow, 0, w, 0, y, w, 1)
            }
            return out
        } catch (e: Exception) {
            out.recycle()
            throw e
        }
    } finally {
        if (focused !== photo && focused !== blurred) focused.recycle()
        if (soft !== photo && soft !== blurred && soft !== focused) soft.recycle()
    }
}

internal fun mixPhoto(frost: Int, detail: Int, amount: Float): Int {
    val t = (amount.coerceIn(0f, 1f) * 256f).roundToInt()
    val u = 256 - t
    val rb = ((frost and 0x00ff00ff) * u + (detail and 0x00ff00ff) * t) ushr 8 and 0x00ff00ff
    val g = ((frost and 0x0000ff00) * u + (detail and 0x0000ff00) * t) ushr 8 and 0x0000ff00
    return 0xff000000.toInt() or rb or g
}
