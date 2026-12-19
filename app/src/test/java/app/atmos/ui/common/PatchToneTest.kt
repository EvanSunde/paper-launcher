package app.atmos.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PatchToneTest {
    private fun ratio(a: Float, b: Float) = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
    /** Patch brightness is read from gamma-encoded pixels; contrast is defined on linear light. */
    private fun linear(g: Float) = Math.pow(g.toDouble(), 2.2).toFloat()

    @Test fun inkReadsOnItsOwnPatch() {
        // A saturated wallpaper accent, the kind that used to sit on any patch unchanged.
        val accent = Color(0xFF3B7BD9)
        val sky = PatchTone.of(0.70f, 0.82f, 0.90f)
        val shadow = PatchTone.of(0.04f, 0.10f, 0.18f)
        assertTrue(sky.light); assertFalse(shadow.light)
        // Contrast against the patch's *worst* side.
        assertTrue(ratio(sky.ink(accent).luminance(), linear(0.70f)) >= 4.5f)
        assertTrue(ratio(shadow.ink(accent).luminance(), linear(0.18f)) >= 4.5f)
    }

    @Test fun mixedGroundAsksForAHalo() {
        assertTrue(PatchTone.of(0.05f, 0.45f, 0.90f).mixed)
        assertFalse(PatchTone.of(0.40f, 0.50f, 0.60f).mixed)
    }
}
