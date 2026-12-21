package app.atmos

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RenderNode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.atmos.ui.glass.Backdrop
import app.atmos.ui.glass.FrostProgram
import app.atmos.ui.glass.GlassSpec
import app.atmos.ui.glass.drawFrost
import app.atmos.ui.glass.prefilterFrost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
// Robolectric uses an older Skia without shader.eval for SDK 34 and below.
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FrostTest {
    @Test fun fiveSamplesStayAlignedAndClampAtTheWallpaperEdges() {
        val source = Bitmap.createBitmap(9, 11, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
            setPixel(4, 5, Color.WHITE)
            setPixel(0, 0, Color.WHITE)
        }
        val blur = source.asImageBitmap()
        val result = prefilterFrost(blur, 72, 88, 16f).asAndroidBitmap()
        fun check(x: Int, y: Int, expected: Float) {
            val pixel = result.getPixel(x, y)
            assertEquals(255, Color.alpha(pixel))
            assertEquals(expected, Color.red(pixel) / 255f, 0.01f)
        }
        check(4, 5, 0.36f)
        check(2, 5, 0.16f)
        check(6, 5, 0.16f)
        check(4, 3, 0.16f)
        check(4, 7, 0.16f)
        check(3, 5, 0f)
        check(0, 0, 0.68f)
        assertEquals(Color.WHITE, source.getPixel(4, 5))
    }

    @Test fun materialCompilesAndReusesThePreparedTexture() {
        val blur = Bitmap.createBitmap(9, 11, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }.asImageBitmap()
        val backdrop = Backdrop(blur, 72, 88, 0f, frost = prefilterFrost(blur, 72, 88, 12f))
        val program = FrostProgram.get(backdrop)
        assertNotNull(program)
        // Android only accepts RuntimeShader on a hardware canvas. Record the actual draw
        // so missing uniforms or a failed shader binding cannot silently take the fallback.
        val node = RenderNode("frost").apply { setPosition(0, 0, 72, 88) }
        val canvas = Canvas(node.beginRecording())
        try {
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(72f, 88f)) {
                assertTrue(drawFrost(backdrop, GlassSpec(), 0f, 0f, 12f, 0f,
                    androidx.compose.ui.graphics.Color.Black, 0.5f, lightGlass = false))
            }
        } finally {
            node.endRecording()
        }
        assertSame(program, FrostProgram.get(backdrop))
        assertTrue(node.hasDisplayList())
    }
}
