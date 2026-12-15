package app.atmos

import app.atmos.wallpaper.SpatialDepth
import app.atmos.wallpaper.SpatialMap
import app.atmos.wallpaper.reliableNearIsland
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialDepthTest {
    @Test fun mapInterpolatesTheContinuousPlaneAndClampsImageEdges() {
        val m = SpatialMap(2, 2, byteArrayOf(0, 255.toByte(), 255.toByte(), 0))
        assertEquals(0.5f, m.near(0.5f, 0.5f), 0.001f)
        assertEquals(1f, m.near(2f, -1f), 0.001f)
    }

    @Test fun flatAndInvalidDepthNeverPretendToCreateLayers() {
        assertNull(SpatialDepth.normalizeDepth(FloatArray(64 * 64) { 5f }, 64, 64, 32, 32))
        assertNull(SpatialDepth.normalizeDepth(FloatArray(64 * 64) { Float.NaN }, 64, 64, 32, 32))
    }

    @Test fun outlierDoesNotFlattenUsefulNearAndFarDepth() {
        val raw = FloatArray(64 * 64) { if (it % 64 < 32) 1f else 5f }
        raw[9] = 100_000f
        val m = checkNotNull(SpatialDepth.normalizeDepth(raw, 64, 64, 32, 32))
        assertTrue(m.near(0.2f, 0.5f) < 0.1f)
        assertTrue(m.near(0.8f, 0.5f) > 0.9f)
    }

    @Test fun aSmoothRampAcrossTheWallpaperIsNotAClockOccluder() {
        val m = SpatialMap(40, 60, ByteArray(40 * 60) { ((it % 40) * 255 / 39).toByte() })
        assertNull(reliableNearIsland(m))
    }

    @Test fun oneSeparatedNearIslandCanOccludeTheClock() {
        val m = SpatialMap(40, 60, ByteArray(40 * 60) {
            val x = it % 40; val y = it / 40
            if (x in 13..26 && y in 12..35) 240.toByte() else 40
        })
        val mask = checkNotNull(reliableNearIsland(m))
        assertTrue(mask.alpha(0.5f, 0.4f) > 0.95f)
        assertTrue(mask.alpha(0.1f, 0.4f) < 0.05f)
    }
}
