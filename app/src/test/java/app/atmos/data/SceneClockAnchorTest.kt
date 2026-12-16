package app.atmos.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SceneClockAnchorTest {
    @Test fun tapStaysAtFootprintCenterWhenClockSizeChanges() {
        val anchor = SceneClockAnchor.of(.55f, .38f)!!
        assertEquals(220f, anchor.x(400f, 70f, 26f) + 35f, .001f)
        assertEquals(220f, anchor.x(400f, 150f, 26f) + 75f, .001f)
        assertEquals(304f, anchor.y(800f, 200f, 50f, 600f) + 100f, .001f)
    }

    @Test fun edgeTapsPreserveMarginsAndDock() {
        val anchor = SceneClockAnchor.of(1.2f, 1.4f, true)!!
        assertEquals(250f, anchor.x(400f, 120f, 30f), .001f)
        assertEquals(505f, anchor.y(800f, 95f, 50f, 600f), .001f)
        assertEquals(true, anchor.overlap)
        assertNull(SceneClockAnchor.of(Float.NaN, .3f))
    }
}
