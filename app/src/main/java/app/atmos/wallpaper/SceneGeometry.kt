package app.atmos.wallpaper

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * What one photo's depth says about the camera that took it and the light it was taken in. This is
 * single-view: it is read from the depth map and the pixels, not from a multi-view camera solve.
 *
 * - [horizon]: where the far distance meets the near ground (0 = top, 1 = bottom), or null if the
 *   photo has no deep background (a portrait against a wall, a close-up).
 * - [roll]: how much the ground plane leans (radians, + = the right side is nearer/lower).
 * - [pitch]: whether the camera looked down (+) or up (-), from where the horizon sits.
 * - [lightX], [lightY]: the direction the photo's light came from, in the image plane (unit vector,
 *   y down), with [lightConfidence] 0..1. Read by fitting brightness against the surfaces' slopes.
 * - [haze]: the colour of the photo's own distance (0xRRGGBB), used for atmosphere.
 */
data class SceneGeometry(
    val horizon: Float?,
    val roll: Float,
    val pitch: Float,
    val lightX: Float,
    val lightY: Float,
    val lightConfidence: Float,
    val haze: Int,
) {
    companion object {
        private const val RELIEF = 7f
        private const val FOV_Y = 1.0f

        fun estimate(map: SpatialMap, photo: Bitmap): SceneGeometry {
            val w = map.width; val h = map.height
            val small = Bitmap.createScaledBitmap(photo, w, h, true)
            val px = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
            if (small !== photo) small.recycle()
            val near = FloatArray(w * h) { (map.proximity[it].toInt() and 255) / 255f }
            val luma = FloatArray(w * h) { val c = px[it]; (0.2126f * (c shr 16 and 255) + 0.7152f * (c shr 8 and 255) + 0.0722f * (c and 255)) / 255f }
            return estimate(w, h, near, luma, px)
        }

        /** Pure version for tests: [near] and [luma] are w×h in 0..1, [rgb] packed colours (optional). */
        internal fun estimate(w: Int, h: Int, near: FloatArray, luma: FloatArray, rgb: IntArray? = null): SceneGeometry {
            val s = box(near, w, h)
            fun at(x: Int, y: Int) = s[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)]

            // Horizon: the steepest rise of row-average nearness in the upper three quarters.
            val rows = FloatArray(h) { y -> var t = 0f; for (x in 0 until w) t += s[y * w + x]; t / w }
            val lo = rows.minOrNull() ?: 0f; val hi = rows.maxOrNull() ?: 0f
            var horizon: Float? = null
            if (hi - lo > 0.25f && rows.take(h / 5).average() < lo + 0.35f * (hi - lo)) {
                var best = 0f; var at = -1
                val step = (h / 40).coerceAtLeast(1)
                for (y in step until (h * 3 / 4)) {
                    val rise = rows[(y + step).coerceAtMost(h - 1)] - rows[y - step]
                    if (rise > best) { best = rise; at = y }
                }
                if (at > 0 && best > 0.04f) horizon = at / (h - 1f)
            }

            // Roll: the ground's nearness rises toward the bottom; any sideways lean of that rise is roll.
            var gxSum = 0f; var gySum = 0f
            for (y in (h * 11 / 20) until h) for (x in 1 until w - 1) {
                val gx = at(x + 1, y) - at(x - 1, y); val gy = at(x, y + 1) - at(x, y - 1)
                if (gy > 0f) { gxSum += gx; gySum += gy }
            }
            val roll = if (gySum > 1e-3f) atan2(gxSum, gySum).coerceIn(-0.21f, 0.21f) else 0f
            val pitch = horizon?.let { (0.5f - it) * FOV_Y } ?: 0f

            // Light: on sloped, reasonably near surfaces, brightness ≈ a + b·nx + c·ny. (b, c) points to the light.
            var n = 0; var sx = 0f; var sy = 0f; var sl = 0f
            var sxx = 0f; var syy = 0f; var sxy = 0f; var sxl = 0f; var syl = 0f; var sll = 0f
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val i = y * w + x
                if (s[i] < 0.12f) continue
                val gx = at(x + 1, y) - at(x - 1, y); val gy = at(x, y + 1) - at(x, y - 1)
                if (abs(gx) + abs(gy) < 0.006f) continue
                var nx = -gx * RELIEF; var ny = -gy * RELIEF
                val len = sqrt(nx * nx + ny * ny + 1f); nx /= len; ny /= len
                val l = luma[i]
                n++; sx += nx; sy += ny; sl += l
                sxx += nx * nx; syy += ny * ny; sxy += nx * ny; sxl += nx * l; syl += ny * l; sll += l * l
            }
            var lightX = 0f; var lightY = -1f; var conf = 0f
            if (n > w * h / 50) {
                val mx = sx / n; val my = sy / n; val ml = sl / n
                val cxx = sxx / n - mx * mx; val cyy = syy / n - my * my; val cxy = sxy / n - mx * my
                val cxl = sxl / n - mx * ml; val cyl = syl / n - my * ml; val cll = sll / n - ml * ml
                val det = cxx * cyy - cxy * cxy
                if (det > 1e-7f && cll > 1e-6f) {
                    val b = (cyy * cxl - cxy * cyl) / det
                    val c = (cxx * cyl - cxy * cxl) / det
                    val mag = sqrt(b * b + c * c)
                    if (mag > 1e-4f) {
                        lightX = b / mag; lightY = c / mag
                        // Share of brightness variance the slopes explain: how much the light shapes the photo.
                        val r2 = ((b * cxl + c * cyl) / cll).coerceIn(0f, 1f)
                        conf = (r2 * 3f).coerceIn(0f, 1f) * (n / (w * h * 0.15f)).coerceIn(0f, 1f)
                    }
                }
            }

            // Haze: the average colour of the far distance just below the horizon (or the far pixels).
            var hr = 0f; var hg = 0f; var hb = 0f; var hn = 0
            val y0 = horizon?.let { (it * h).toInt() } ?: (h / 5)
            val y1 = (y0 + h / 8).coerceAtMost(h)
            if (rgb != null) for (y in (y0 - h / 20).coerceAtLeast(0) until y1) for (x in 0 until w) {
                val i = y * w + x
                if (s[i] > 0.35f) continue
                val c = rgb[i]; hr += c shr 16 and 255; hg += c shr 8 and 255; hb += c and 255; hn++
            }
            val haze = if (hn > 0) ((hr / hn).toInt() shl 16) or ((hg / hn).toInt() shl 8) or (hb / hn).toInt() else 0xC8D2DC

            return SceneGeometry(horizon, roll, pitch, lightX, lightY, conf, haze)
        }

        private fun box(a: FloatArray, w: Int, h: Int): FloatArray {
            val out = FloatArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                var t = 0f
                for (oy in -1..1) for (ox in -1..1) t += a[(y + oy).coerceIn(0, h - 1) * w + (x + ox).coerceIn(0, w - 1)]
                out[y * w + x] = t / 9f
            }
            return out
        }
    }
}
