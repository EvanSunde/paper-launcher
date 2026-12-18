package app.atmos

import app.atmos.ui.MotionBudget
import org.junit.Assert.*
import org.junit.Test

class MotionBudgetTest {
    @Test fun idleSensorNoiseDoesNotWakeGlass() {
        var last = 0f
        repeat(1200) {
            val next = MotionBudget.axis(if (it % 2 == 0) 0.006f else -0.007f, last)
            assertEquals(last, next, 0f)
            assertFalse(MotionBudget.stirsGlass(next - last, 0f))
            last = next
        }
    }

    @Test fun slowTiltAccumulatesAndReturnsExactlyToCenter() {
        var last = 0f
        repeat(101) { last = MotionBudget.axis(it / 1000f, last) }
        assertEquals(0.1f, last, 0.007f)
        assertEquals(last, MotionBudget.axis(last + 0.002f, last), 0f)
        assertEquals(0f, MotionBudget.axis(0.004f, last), 0f)
        assertTrue(MotionBudget.stirsGlass(-0.02f, 0.012f))
    }

    @Test fun aStationaryTiltDoesNotRedrawEveryPane() {
        val random = kotlin.random.Random(7)
        repeat(600) {
            val next = 0.1f + (random.nextFloat() - 0.5f) * 0.01f
            assertEquals(0.1f, MotionBudget.axis(next, 0.1f), 0f)
            assertEquals(0.1f, MotionBudget.glassLight(next, 0.1f), 0f)
        }
    }

    @Test fun glassTracksLargeTurnsAndResetsWithoutChatter() {
        assertEquals(0.05f, MotionBudget.glassLight(0.05f, 0f), 0f)
        assertEquals(0f, MotionBudget.glassLight(0f, 0.003f), 0f)
        assertEquals(0f, MotionBudget.axis(0.011f, 0f), 0f)
        assertEquals(0f, MotionBudget.axis(0.004f, 0.009f), 0f)
        assertFalse(MotionBudget.stirsGlass(0.007f, 0.006f))
    }

    @Test fun continuousWaterSlowsOnlyAfterRevealAndMovementSettle() {
        assertEquals(0L, MotionBudget.waterDelayMs(4.9f, 0f))
        assertEquals(0L, MotionBudget.waterDelayMs(30f, 0.25f))
        assertTrue(MotionBudget.waterDelayMs(30f, 0.01f) >= 40L)
    }
}
