package app.atmos

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.atmos.ui.clock.drawRefractedPatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ClockOpticsTest {
    private fun drawLens(strength: Float, area: Rect = Rect(0f, 0f, 64f, 64f)): Bitmap {
        val photo = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(photo).apply {
            drawColor(Color.RED)
            drawRect(48f, 0f, 64f, 64f, Paint().apply { color = Color.BLUE })
        }
        val target = photo.copy(Bitmap.Config.ARGB_8888, true)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(target.asImageBitmap()), Size(64f, 64f)) {
            drawRefractedPatch(this, photo.asImageBitmap(), 64, 64, Offset.Zero, area, 1f, strength, 1f)
        }
        return target
    }

    @Test fun thePortableLensMovesActualWallpaperPixels() {
        val original = drawLens(0f).getPixel(49, 32)
        val refracted = drawLens(1f).getPixel(49, 32)
        assertTrue(Color.blue(original) > Color.red(original))
        assertTrue(Color.red(refracted) > Color.blue(refracted))
    }

    @Test fun thePortableLensDoesNotDrawOutsideTheClockArea() {
        val bounded = drawLens(1f, Rect(0f, 10f, 62f, 52f))
        assertEquals(Color.BLUE, bounded.getPixel(49, 2))
        assertEquals(Color.BLUE, bounded.getPixel(49, 60))
    }
}
