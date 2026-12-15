package app.atmos

import app.atmos.ui.clock.GlassLook
import app.atmos.ui.clock.glassMaterial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassLookTest {
    @Test fun fillAndDetailControlsChangeDifferentMaterialProperties() {
        val base = glassMaterial(GlassLook(bleed = 0f, fill = 0f), 0f, 0f)
        val moreFill = glassMaterial(GlassLook(bleed = 0f, fill = 1f), 0f, 0f)
        val moreBleed = glassMaterial(GlassLook(bleed = 1f, fill = 0f), 0f, 0f)
        assertTrue(moreFill.pigment > base.pigment)
        assertEquals(base.colorDetail, moreFill.colorDetail, 0.0001f)
        assertTrue(moreBleed.colorDetail > base.colorDetail)
        assertEquals(base.pigment, moreBleed.pigment, 0.0001f)
    }

    @Test fun largeForegroundUsesLessGlareWithoutWeakeningTheDigits() {
        val look = GlassLook(bleed = 1f, fill = 0.4f)
        val detail = glassMaterial(look, 0.1f, 0f)
        val quiet = glassMaterial(look, 0.65f, 0.5f)
        assertTrue(quiet.gleam < detail.gleam && quiet.chromaticRim < detail.chromaticRim)
        assertTrue(quiet.pigment > detail.pigment)
        val unrestrained = glassMaterial(look.copy(respectSubject = false), 0.65f, 0f)
        assertEquals(detail.colorDetail, unrestrained.colorDetail, 0.0001f)
    }
}
