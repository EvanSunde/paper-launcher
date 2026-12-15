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
import app.atmos.wallpaper.SpatialMap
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
        val mesh = SpatialWarp(SpatialScene(image, map, null), 22f, drawerProgress = { progress }).mesh()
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
}
