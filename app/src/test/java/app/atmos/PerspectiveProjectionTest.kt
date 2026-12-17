package app.atmos

import app.atmos.ui.clock.PerspectiveProjection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PerspectiveProjectionTest {
    @Test fun projectionStaysInsideEnvelopeAndPreservesStrokeOrder() {
        for (strength in listOf(0f, 0.25f, 0.7f, 1f))
            for (yaw in listOf(-1f, 0f, 1f))
                for (pitch in listOf(-1f, 0f, 1f)) {
                    val p = PerspectiveProjection(strength, yaw, pitch)
                    val step = 0.05f
                    for (i in 0..40) for (j in 0..40) {
                        val x = i * step - 1f
                        val y = j * step - 1f
                        val px = p.x(x, y); val py = p.y(x, y)
                        assertTrue(px in -1.00001f..1.00001f && py in -1.00001f..1.00001f)
                        if (i < 40) assertTrue((p.x(x + step, y) - px) / step > 0.44f)
                        if (j < 40) assertTrue((p.y(x, y + step) - py) / step > 0.61f)
                    }
                }
    }

    @Test fun noSceneStillWrapsAndZeroStrengthIsNeutral() {
        val neutral = PerspectiveProjection(0f, 1f, -1f)
        val plainScene = PerspectiveProjection(1f, 0f, 0f)
        assertEquals(0.45f, neutral.x(0.45f, -0.65f), 0.00001f)
        assertEquals(-0.65f, neutral.y(0.45f, -0.65f), 0.00001f)
        assertTrue(plainScene.y(0.9f, -0.75f) > plainScene.y(0f, -0.75f))
    }
}
