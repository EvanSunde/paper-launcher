package app.atmos

import android.graphics.Bitmap
import android.graphics.RenderNode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.atmos.ui.common.IconLens.drawBead
import app.atmos.ui.glass.Backdrop
import app.atmos.ui.glass.GlassSpec
import app.atmos.ui.glass.LiquidField
import app.atmos.ui.glass.ShaderProgram
import app.atmos.ui.glass.drawFrost
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShaderDrawTest {
    @Test fun onlyBitIdenticalUniformsOnTheSameProgramAreSkipped() {
        val source = """
            uniform float x;
            uniform float2 origin;
            uniform float3 light;
            uniform float4 tint;
            half4 main(float2 p) { return half4(light * x, origin.y) * tint; }
        """
        val program = ShaderProgram(source)
        with(program) {
            assertTrue(setFloatUniform("x", 0f))
            assertFalse(setFloatUniform("x", 0f))
            assertTrue(setFloatUniform("x", -0f))
            assertTrue(setFloatUniform("origin", 1f, 2f))
            assertTrue(setFloatUniform("origin", 1f, 3f))
            assertTrue(setFloatUniform("origin", 1f, 2f))
            assertFalse(setFloatUniform("origin", 1f, 2f))
            assertTrue(setFloatUniform("light", 0f, 0f, 1f))
            assertTrue(setFloatUniform("light", 0f, 0f, 0f))
            assertFalse(setFloatUniform("light", 0f, 0f, 0f))
            assertTrue(setFloatUniform("tint", 1f, 1f, 1f, 1f))
            assertTrue(setFloatUniform("tint", 1f, 1f, 1f, 0.5f))
            assertFalse(setFloatUniform("tint", 1f, 1f, 1f, 0.5f))
        }
        assertTrue(ShaderProgram(source).setFloatUniform("origin", 1f, 2f))
    }

    @Test fun iconGridCanShareAProgramAcrossPositionsAndTints() = record { backdrop ->
        repeat(24) { i ->
            val tint = if (i % 2 == 0) Color.Red else Color.Blue
            assertTrue(drawBead(backdrop, (i % 4) * 72f, (i / 4) * 72f, 288, 432, 0.5f, 0.4f, 0.7f, tint, 0.5f))
        }
    }

    @Test fun movingFrostCanShareAProgramWhileTouchAndTiltChange() = record { backdrop ->
        val liquid = LiquidField()
        val spec = GlassSpec()
        repeat(60) { i ->
            liquid.touchY.floatValue = 432f - i
            liquid.tiltX.floatValue = i / 60f
            assertTrue(drawFrost(backdrop, spec, 0f, 360f - i, 12f, 0f, Color.Black, 0.5f, false, field = liquid))
        }
    }

    private fun record(draw: DrawScope.(Backdrop) -> Unit) {
        val blur = Bitmap.createBitmap(36, 54, Bitmap.Config.ARGB_8888).asImageBitmap()
        val backdrop = Backdrop(blur, 288, 432, 0f)
        val node = RenderNode("shader").apply { setPosition(0, 0, 72, 72) }
        val canvas = Canvas(node.beginRecording())
        try {
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(72f, 72f)) {
                draw(backdrop)
            }
        } finally {
            node.endRecording()
        }
        assertTrue(node.hasDisplayList())
    }
}
