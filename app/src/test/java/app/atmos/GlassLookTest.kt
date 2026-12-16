package app.atmos

import app.atmos.ui.clock.GlassLook
import app.atmos.ui.clock.glassMaterial
import app.atmos.ui.clock.glassDensityWeight
import app.atmos.ui.clock.glassDensitySaturation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassLookTest {
    @Test fun densityChangesOnlyWallpaperSampleWeight() {
        val base = GlassLook()
        val light = glassMaterial(base.copy(density = 0f), 0.25f, 0.35f)
        val dense = glassMaterial(base.copy(density = 1f), 0.25f, 0.35f)
        assertTrue(glassDensityWeight(light.density) < glassDensityWeight(dense.density))
        assertEquals(1f, glassDensityWeight(base.density), 0.0001f)
        assertEquals(1f, glassDensityWeight(Float.NaN), 0.0001f)
        assertEquals(1f, glassDensitySaturation(base.density), 0.0001f)
        assertTrue(glassDensitySaturation(light.density) < 1f)
        assertTrue(glassDensitySaturation(dense.density) > 1f)
        assertEquals(light, dense.copy(density = light.density))
        assertEquals(base.refractionAmount, base.copy(density = 1f).refractionAmount, 0f)
    }

    @Test fun fillAndDetailControlsChangeDifferentMaterialProperties() {
        val base = glassMaterial(GlassLook(bleed = 0f, fill = 0f), 0f, 0f)
        val moreFill = glassMaterial(GlassLook(bleed = 0f, fill = 1f), 0f, 0f)
        val moreBleed = glassMaterial(GlassLook(bleed = 1f, fill = 0f), 0f, 0f)
        assertTrue(moreFill.pigment > base.pigment)
        assertEquals(base.colorDetail, moreFill.colorDetail, 0.0001f)
        assertTrue(moreBleed.colorDetail > base.colorDetail)
        assertEquals(base.pigment, moreBleed.pigment, 0.0001f)
    }

    @Test fun theOriginalHighlightCanBeTunedWithoutChangingTheGlassFill() {
        val stock = glassMaterial(GlassLook(), 0.1f, 0f)
        val quiet = glassMaterial(GlassLook(edgeStrength = 0.4f), 0.1f, 0f)
        val off = glassMaterial(GlassLook(litEdge = false), 0.1f, 0f)
        assertEquals(0.79f, stock.gleam, 0.001f)
        assertEquals(stock.gleam * 0.4f, quiet.gleam, 0.001f)
        assertEquals(0f, off.gleam, 0.001f)
        assertEquals(stock.pigment, off.pigment, 0.001f)
        assertEquals(stock.colorDetail, off.colorDetail, 0.001f)
    }

    @Test fun refractionCanBeDisabledWithoutLosingItsTuning() {
        val look = GlassLook(refractionStrength = 0.45f)
        assertEquals(0.45f, look.refractionAmount, 0.001f)
        val off = look.copy(refractWallpaper = false)
        assertEquals(0f, off.refractionAmount, 0.001f)
        assertEquals(0.45f, off.copy(refractWallpaper = true).refractionAmount, 0.001f)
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
