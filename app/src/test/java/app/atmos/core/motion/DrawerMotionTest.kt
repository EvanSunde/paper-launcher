package app.atmos.core.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerMotionTest {
    @Test fun projectionUsesDirectionAndPosition() {
        assertEquals(1f, DrawerMotion.target(0.20f, 4f), 0f)
        assertEquals(0f, DrawerMotion.target(0.80f, -4f), 0f)
        assertEquals(0f, DrawerMotion.target(0.30f, 0.25f), 0f)
        assertEquals(1f, DrawerMotion.target(0.70f, -0.25f), 0f)
        assertEquals(0f, DrawerMotion.target(0.01f, 90f), 0f)
    }

    @Test fun fasterFlicksAndShorterPathsSettleSoonerInBothDirections() {
        for (target in listOf(0f, 1f)) {
            val direction = if (target == 1f) 1f else -1f
            val times = listOf(0f, 1f, 3f, 7f).map { speed ->
                DrawerMotion.settle(0.5f, target, direction * speed, 1f, true).millis
            }
            assertTrue(times.zipWithNext().all { (slower, faster) -> faster < slower })
            val nearby = DrawerMotion.settle(target - 0.05f * direction, target, 0f, 1f, true)
            assertTrue(nearby.millis < times.first())
        }
    }

    @Test fun pathNeverReboundsOrOvershoots() {
        for (speed in listOf(-9f, 0f, 2f, 9f, 90f)) {
            val motion = DrawerMotion.settle(0.6f, 1f, speed, 1f, true)
            val values = (0..100).map { motion.fraction(it / 100f) }
            assertEquals(0f, values.first(), 0f)
            assertEquals(1f, values.last(), 0f)
            assertTrue(values.zipWithNext().all { (a, b) -> a <= b })
        }
    }

    @Test fun backIsBriskAndMotionOffIsInstant() {
        assertTrue(DrawerMotion.settle(1f, 0f, 0f, 1f, false).millis <= 185)
        assertEquals(0, DrawerMotion.settle(0.4f, 1f, 9f, 0f, true).millis)
    }
}
