package app.atmos.wallpaper

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DepthLayersTest {
    @Test fun croppedLayersKeepTheirOffsetsAndInvalidMasksClearOldFiles() {
        val analyzer = SceneAnalyzer(RuntimeEnvironment.getApplication())
        val id = "depth-rows"
        val photo = Bitmap.createBitmap(240, 320, Bitmap.Config.ARGB_8888)
        photo.eraseColor(Color.BLUE)
        val box = Rect(80, 120, 160, 200)
        val conf = FloatArray(photo.width * photo.height)
        for (y in box.top until box.bottom) for (x in box.left until box.right) {
            photo.setPixel(x, y, Color.RED)
            conf[y * photo.width + x] = 1f
        }
        val base = runBlocking { analyzer.analyze(id, photo, deep = false) }
        fun analyze() = analyzer.fromConfidence(id, photo, base, conf, photo.width, photo.height)
        assertEquals(box, analyze().subjectBox)
        val cut = checkNotNull(BitmapFactory.decodeFile(analyzer.cutoutFile(id).path))
        assertEquals(box.width(), cut.width)
        assertEquals(box.height(), cut.height)
        assertEquals(Color.RED, cut.getPixel(40, 40))
        val plate = checkNotNull(BitmapFactory.decodeFile(analyzer.plateFile(id).path))
        val region = SceneAnalyzer.plateRect(box, photo.width, photo.height)
        assertEquals(region.width(), plate.width)
        assertEquals(region.height(), plate.height)
        assertTrue(Color.blue(plate.getPixel(plate.width / 2, plate.height / 2)) > 200)
        assertEquals(Color.RED, photo.getPixel(120, 160))
        conf.fill(0f)
        assertNull(analyze().subjectBox)
        assertFalse(analyzer.cutoutFile(id).exists())
        assertFalse(analyzer.plateFile(id).exists())
    }
}
