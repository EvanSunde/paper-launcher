package app.atmos.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class SceneGeometryTest {
    private val w = 90
    private val h = 160

    /** Sky (far) above [horizon], ground rising toward the viewer below it, optionally leaning. */
    private fun landscape(horizon: Float, lean: Float = 0f) = FloatArray(w * h) { i ->
        val x = i % w; val y = i / w
        val v = y / (h - 1f); val u = x / (w - 1f)
        if (v < horizon) 0.02f else (0.15f + 0.85f * (v - horizon) / (1f - horizon) + lean * (u - 0.5f)).coerceIn(0f, 1f)
    }

    @Test fun findsTheHorizon() {
        val g = SceneGeometry.estimate(w, h, landscape(0.4f), FloatArray(w * h) { 0.5f })
        val at = g.horizon ?: error("no horizon")
        assertEquals(0.4f, at, 0.06f)
        // Horizon above the middle: the camera looked down a little.
        assertTrue(g.pitch > 0f)
    }

    @Test fun noHorizonWithoutDeepBackground() {
        val flat = FloatArray(w * h) { 0.6f + 0.05f * ((it % w) / w.toFloat()) }
        assertNull(SceneGeometry.estimate(w, h, flat, FloatArray(w * h) { 0.5f }).horizon)
    }

    @Test fun leaningGroundReadsAsRoll() {
        val right = SceneGeometry.estimate(w, h, landscape(0.35f, lean = 0.3f), FloatArray(w * h) { 0.5f })
        val left = SceneGeometry.estimate(w, h, landscape(0.35f, lean = -0.3f), FloatArray(w * h) { 0.5f })
        assertTrue("right ${right.roll}", right.roll > 0.02f)
        assertTrue("left ${left.roll}", left.roll < -0.02f)
    }

    @Test fun readsLightFromTheLeft() {
        // A dome in front of a far wall, lit from the left: its left flank is bright, its right flank dark.
        val near = FloatArray(w * h); val luma = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = (x - w / 2f) / (w * 0.4f); val dy = (y - h / 2f) / (w * 0.4f)
            val r2 = dx * dx + dy * dy
            val z = if (r2 < 1f) sqrt(1f - r2) else 0f
            near[y * w + x] = 0.2f + 0.7f * z
            // Lambert with light from the left (-x): normal x of a dome is dx.
            luma[y * w + x] = (0.45f + 0.4f * (-dx) * z.coerceAtLeast(0.1f)).coerceIn(0f, 1f)
        }
        val g = SceneGeometry.estimate(w, h, near, luma)
        assertTrue("lightX ${g.lightX}", g.lightX < -0.7f)
        assertTrue("confidence ${g.lightConfidence}", g.lightConfidence > 0.2f)
    }
}
