package app.atmos

import app.atmos.ui.clock.GlassLook
import app.atmos.ui.clock.WaterlineMode
import app.atmos.ui.clock.glassOutlineContrast
import app.atmos.ui.clock.waterlineFraction
import app.atmos.ui.clock.waterRippleMotion
import app.atmos.ui.clock.glassMaterial
import app.atmos.ui.clock.glassDensityWeight
import app.atmos.ui.clock.glassDensitySaturation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassLookTest {
    @Test fun glassContrastAdaptsOnlyWhenAutoIsOn() {
        val automatic = GlassLook()
        val manual = automatic.copy(autoContrast = false, contrast = 0.82f)
        assertTrue(glassOutlineContrast(automatic, 0.9f, true) > glassOutlineContrast(automatic, 0.05f, true))
        assertEquals(0.82f, glassOutlineContrast(manual, 0.95f, true), 0f)
        assertEquals(0.82f, glassOutlineContrast(manual, 0.05f, false), 0f)
        assertEquals(glassMaterial(automatic, 0.3f, 0.4f), glassMaterial(manual, 0.3f, 0.4f))
    }

    @Test fun waterKeepsAVisibleSurfaceWithoutAHorizonUnlessHidden() {
        assertEquals(0.44f, waterlineFraction(WaterlineMode.Auto, null, 0.5f)!!, 0f)
        assertEquals(0.44f, waterlineFraction(WaterlineMode.Auto, -1f, 0.5f)!!, 0f)
        assertEquals(0.60f, waterlineFraction(WaterlineMode.Auto, 0.60f, 0.5f)!!, 0f)
        assertEquals(0.72f, waterlineFraction(WaterlineMode.Manual, 0.45f, 0.72f)!!, 0f)
        org.junit.Assert.assertNull(waterlineFraction(WaterlineMode.Hidden, 0.50f, 0.50f))
    }

    @Test fun rippleStrengthScalesMovementAndSettlesExactlyAtRest() {
        assertEquals(0f, waterRippleMotion(0f, 1f), 0f)
        assertEquals(0f, waterRippleMotion(1f, 0f), 0f)
        assertTrue(waterRippleMotion(0.6f, 0.9f) > waterRippleMotion(0.6f, 0.24f))
        assertTrue(waterRippleMotion(1f, 1f) > waterRippleMotion(4f, 1f))
        assertEquals(0f, waterRippleMotion(5f, 1f), 0f)
    }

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
