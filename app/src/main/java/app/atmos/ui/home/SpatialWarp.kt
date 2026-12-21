package app.atmos.ui.home

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.abs
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import app.atmos.wallpaper.SpatialCamera
import app.atmos.wallpaper.SpatialScene
import kotlin.math.roundToInt

/** Draw-time camera state. All distance lookups and the mesh coordinates are prepared once. */
class SpatialWarp(
    val scene: SpatialScene,
    private val strength: Float,
    private val drawerProgress: () -> Float,
    private val motionFactor: Float = 1f,
    private val protectedClock: () -> RectF? = { null },
    private val camera: SpatialCamera = SpatialCamera.Layered,
    /** The photo's own camera (horizon, roll): the parallax moves along its ground, pivoting at its horizon. */
    private val geometry: app.atmos.wallpaper.SceneGeometry? = null,
) {
    private val rollCos = kotlin.math.cos(geometry?.roll ?: 0f)
    private val rollSin = kotlin.math.sin(geometry?.roll ?: 0f)
    // Sideways tilt runs along the photo's horizon: the iso-depth direction of a ground whose nearness
    // rises along (sin r, cos r) is (cos r, -sin r).
    private fun level(t: Offset) = if (geometry == null) t else Offset(t.x * rollCos + t.y * rollSin, -t.x * rollSin + t.y * rollCos)
    private val worldW = scene.bitmap.width
    private val worldH = scene.bitmap.height

    fun mesh(region: Rect = Rect(0, 0, worldW, worldH)) = Mesh(region)

    /** How far the mesh moves the nearest surfaces right now (px), for effects that must follow it. */
    fun nearShift(tilt: Offset, reveal: Float): Offset {
        val drawer = drawerProgress().coerceIn(0f, 1f)
        val lift = (1f - reveal).coerceIn(0f, 1f)
        val tilt = level(tilt)
        return Offset(tilt.x * strength, (tilt.y - drawer * 0.65f + lift * 0.23f) * strength)
    }

    inner class Mesh(region: Rect) {
        private val horizontal = (region.width().toFloat() / worldW * 23f).roundToInt().coerceIn(4, 23)
        private val vertical = (region.height().toFloat() / worldH * 34f).roundToInt().coerceIn(4, 34)
        private val n = (horizontal + 1) * (vertical + 1)
        private val destination = RectF(region)
        private val original = FloatArray(n * 2)
        private val vertices = FloatArray(n * 2)
        private val near = FloatArray(n)
        private val edge = FloatArray(n)
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

        init {
            var i = 0
            for (y in 0..vertical) for (x in 0..horizontal) {
                val px = region.left + x * region.width().toFloat() / horizontal
                val py = region.top + y * region.height().toFloat() / vertical
                original[i * 2] = px
                original[i * 2 + 1] = py
                val u = px / worldW
                val v = py / worldH
                near[i] = scene.map.near(u, v)
                // Taper at outer picture edges so a perspective move cannot reveal empty pixels.
                val distance = minOf(u, v, 1f - u, 1f - v)
                val slope = maxOf(
                    abs(scene.map.near(u + 0.026f, v) - scene.map.near(u - 0.026f, v)),
                    abs(scene.map.near(u, v + 0.026f) - scene.map.near(u, v - 0.026f)),
                )
                // Sharp depth changes warp first. Ease down the displacement near these edges.
                edge[i] = (distance / 0.11f).coerceIn(0f, 1f) * (1f - 0.48f * slope.coerceIn(0f, 1f))
                i++
            }
        }

        // The sharp and blurred photos share one projection. Liquid drift changes only
        // the enclosing canvas transform, so those frames can also reuse the vertices.
        private var lastTilt = Offset.Unspecified
        private var lastDrawer = Float.NaN
        private var lastLift = Float.NaN
        private var lastX = 0
        private var lastY = 0
        private val lastClock = RectF()

        fun draw(scope: DrawScope, bitmap: Bitmap, origin: IntArray, tiltIn: Offset, reveal: Float, alpha: Float = 1f) {
            if (alpha <= 0f || bitmap.isRecycled) return
            val tilt = level(tiltIn)
            val drawer = drawerProgress().coerceIn(0f, 1f)
            val lift = (1f - reveal).coerceIn(0f, 1f)
            val canvas = scope.drawContext.canvas.nativeCanvas
            paint.alpha = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
            if ((tilt == Offset.Zero && drawer == 0f && lift == 0f) || (strength == 0f && motionFactor == 0f)) {
                canvas.save()
                canvas.translate(-origin[0].toFloat(), -origin[1].toFloat())
                canvas.drawBitmap(bitmap, null, destination, paint)
                canvas.restore()
                return
            }
            val protect = protectedClock()?.takeUnless { it.isEmpty }
            val clockMoved = if (protect == null) !lastClock.isEmpty else protect != lastClock
            if (tilt != lastTilt || drawer != lastDrawer || lift != lastLift ||
                origin[0] != lastX || origin[1] != lastY || clockMoved
            ) {
                project(tilt, drawer, lift, origin, protect)
                lastTilt = tilt
                lastDrawer = drawer
                lastLift = lift
                lastX = origin[0]
                lastY = origin[1]
                if (protect == null) lastClock.setEmpty() else lastClock.set(protect)
            }
            canvas.drawBitmapMesh(bitmap, horizontal, vertical, vertices, 0, null, 0, paint)
        }

        private fun project(tilt: Offset, drawer: Float, lift: Float, origin: IntArray, protect: RectF?) {
            val sx = tilt.x * strength
            val sy = (tilt.y - drawer * 0.65f + lift * 0.23f) * strength
            val dolly = (lift * 0.014f - drawer * 0.021f) * motionFactor
            val feather = (worldW * 0.072f).coerceAtLeast(1f)
            val midX = worldW * 0.5f
            val midY = worldH * (geometry?.horizon?.coerceIn(0.2f, 0.7f) ?: 0.46f)
            for (i in 0 until n) {
                val j = i * 2
                val x = original[j]
                val y = original[j + 1]
                // Glass, water and cutout faces sample the photo directly. Keep their immediate
                // backdrop aligned instead of dragging the wallpaper out from under the glyph.
                val alignment = if (protect == null) 1f else {
                    val px = x - origin[0]; val py = y - origin[1]
                    val dx = maxOf(protect.left - px, px - protect.right, 0f)
                    val dy = maxOf(protect.top - py, py - protect.bottom, 0f)
                    val d = (maxOf(dx, dy) / feather).coerceIn(0f, 1f)
                    d * d * (3f - 2f * d)
                }
                val weight = near[i] * near[i] * edge[i] * alignment
                if (camera == SpatialCamera.Window) {
                    val relativeDepth = windowDepthResponse(near[i])
                    val dx = x - midX
                    val dy = y - midY
                    val yawPitch = (tilt.x * dx / worldW + (tilt.y - 0.35f * drawer) * dy / worldH) * 0.032f * motionFactor
                    val perspective = windowProjectionScale(yawPitch, relativeDepth) - 1f
                    val safe = edge[i] * alignment
                    vertices[j] = x - origin[0] + (sx * relativeDepth + dx * (perspective + dolly * relativeDepth)) * safe
                    vertices[j + 1] = y - origin[1] + (sy * relativeDepth + dy * (perspective + dolly * relativeDepth)) * safe
                } else {
                    vertices[j] = x - origin[0] + (sx + (x - midX) * dolly) * weight
                    vertices[j + 1] = y - origin[1] + (sy + (y - midY) * dolly) * weight
                }
            }
        }
    }
}

/** Relative to a small camera pivot: the foreground crosses more of the window than the distance. */
internal fun windowDepthResponse(near: Float): Float {
    val depth = near.coerceIn(0f, 1f)
    return (depth - 0.38f) * (1.16f + 0.40f * depth)
}

internal fun windowProjectionScale(turn: Float, relativeDepth: Float): Float =
    1f / (1f - (turn * relativeDepth).coerceIn(-0.045f, 0.045f))
