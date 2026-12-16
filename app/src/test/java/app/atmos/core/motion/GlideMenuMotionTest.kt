package app.atmos.core.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlideMenuMotionTest {
    @Test fun theMenuUsesItsOriginalOpeningAndClosingSprings() {
        assertEquals(0.78f, GlideMenuMotion.open(1f).dampingRatio, 0.0001f)
        assertEquals(520f, GlideMenuMotion.open(1f).stiffness, 0.0001f)
        assertEquals(800f, GlideMenuMotion.open(0.65f).stiffness, 0.0001f)
        assertEquals(1f, GlideMenuMotion.close().dampingRatio, 0.0001f)
        assertEquals(900f, GlideMenuMotion.close().stiffness, 0.0001f)
    }

    @Test fun theMenuUnfoldsMoreVerticallyAndLetsTheOpeningSpringOvershoot() {
        assertEquals(0.55f, GlideMenuMotion.scaleX(0f), 0.0001f)
        assertEquals(0.35f, GlideMenuMotion.scaleY(0f), 0.0001f)
        assertEquals(1f, GlideMenuMotion.scaleY(1f), 0.0001f)
        assertTrue(GlideMenuMotion.scaleY(1.04f) > GlideMenuMotion.scaleX(1.04f))
        assertEquals(1f, GlideMenuMotion.opacity(1.04f), 0.0001f)
    }
}
