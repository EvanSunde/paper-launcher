package app.atmos

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.atmos.ui.home.SpatialWarp
import app.atmos.wallpaper.FocusPlane
import app.atmos.wallpaper.SpatialCamera
import app.atmos.wallpaper.SpatialMap
import app.atmos.wallpaper.buildSpatialFocusPlate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import app.atmos.wallpaper.SpatialScene
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpatialWarpTest {
    @Test fun drawerMovesNearbyPixelsAndPreservesFarEdges() {
        val w = 240
        val h = 320
        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        image.setPixels(IntArray(w * h) { i ->
            val y = i / w
            val x = i % w
            0xff000000.toInt() or (if (y < 24) 0x425364 else if ((y / 8 + x / 8) % 2 == 0) 0xffffff else 0x263446)
        }, 0, w, 0, 0, w, h)
        val map = SpatialMap(2, 3, byteArrayOf(0, 0, -1, -1, -1, -1))
        var progress = 0f
        val clock = android.graphics.RectF()
        val mesh = SpatialWarp(SpatialScene(image, map, null), 22f, drawerProgress = { progress },
            protectedClock = { clock }).mesh()
        fun drawAt(p: Float): IntArray {
            progress = p
            val target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(target.asImageBitmap()), Size(w.toFloat(), h.toFloat())) {
                mesh.draw(this, image, intArrayOf(0, 0), Offset.Zero, 1f)
            }
            return IntArray(w * h).also { target.getPixels(it, 0, w, 0, 0, w, h) }
        }
        val closed = drawAt(0f)
        val open = drawAt(1f)
        assertFalse(closed.contentEquals(open))
        assertArrayEquals(open, drawAt(1f))
        // The real clock rect mutates in place. Identical motion must still pick up its new bounds.
        clock.set(20f, 80f, 220f, 270f)
        assertFalse(open.contentEquals(drawAt(1f)))
        clock.setEmpty()
        assertArrayEquals(open, drawAt(1f))
        // Fixed edge geometry can still vary by one or two color values due to native
        // bilinear rounding at a triangle boundary. Check coverage and tolerate only that.
        assertTrue((0 until w).all { x ->
            open[x] ushr 24 == 255 && (0..2).all { c ->
                val shift = c * 8
                kotlin.math.abs(((closed[x] ushr shift) and 255) - ((open[x] ushr shift) and 255)) <= 2
            }
        })
        assertArrayEquals(closed, drawAt(0f))
    }
    @Test fun drawerFocusPlateProtectsOnlyTheChosenDepthBand() = runBlocking {
        val sharp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFCF7830.toInt()) }
        val frost = Bitmap.createBitmap(10, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF282838.toInt()) }
        val map = SpatialMap(12, 8, ByteArray(12 * 8) { i -> if (i % 12 < 6) 210.toByte() else 45.toByte() })
        val near = buildSpatialFocusPlate(sharp, frost.asImageBitmap(), map, FocusPlane.Foreground, 1f)!!
        val far = buildSpatialFocusPlate(sharp, frost.asImageBitmap(), map, FocusPlane.Distance, 1f)!!
        assertTrue(android.graphics.Color.red(near.getPixel(7, 24)) > 175)
        assertEquals(0xFF282838.toInt(), near.getPixel(57, 24))
        assertEquals(0xFF282838.toInt(), far.getPixel(7, 24))
        assertTrue(android.graphics.Color.red(far.getPixel(57, 24)) > 175)
    }

    @Test fun virtualWindowChangesTheInteriorWithoutUncoveringTheEdges() {
        val w = 144; val h = 192
        val photo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        photo.setPixels(IntArray(w * h) { k ->
            val x = k % w; val y = k / w
            0xFF000000.toInt() or ((x * 1297 + y * 3163) and 0xffffff)
        }, 0, w, 0, 0, w, h)
        val map = SpatialMap(2, 2, byteArrayOf(27, 27, -1, -1))
        val scene = SpatialScene(photo, map, null)
        fun render(camera: SpatialCamera, tilt: Offset): IntArray {
            val mesh = SpatialWarp(scene, 14f, drawerProgress = { 0f }, camera = camera).mesh()
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(out.asImageBitmap()), Size(w.toFloat(), h.toFloat())) {
                mesh.draw(this, photo, intArrayOf(0, 0), tilt, 1f)
            }
            return IntArray(w * h).also { out.getPixels(it, 0, w, 0, 0, w, h) }
        }
        val window = render(SpatialCamera.Window, Offset(0.72f, -0.31f))
        assertFalse(window.contentEquals(render(SpatialCamera.Layered, Offset(0.72f, -0.31f))))
        assertTrue(window.all { it ushr 24 == 255 })
        assertArrayEquals(render(SpatialCamera.Layered, Offset.Zero), render(SpatialCamera.Window, Offset.Zero))
    }

}
