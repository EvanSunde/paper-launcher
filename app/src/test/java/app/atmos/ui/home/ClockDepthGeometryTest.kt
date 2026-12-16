package app.atmos.ui.home

import org.junit.Assert.assertTrue
import org.junit.Test

class ClockDepthGeometryTest {
    @Test fun gentleSlopeIsCoherentAndDirectional() {
        val region = ClockDepthGeometry { x, y -> 0.1f + 0.25f * x + 0.42f * y }
            .region(0.1f, 0.1f, 0.8f, 0.8f)
        assertTrue(region.surface.down > region.surface.across)
        assertTrue(region.surface.confidence > 0.95f)
        assertTrue(region.residual < 0.002f)
    }

    @Test fun distantClearingOutranksCloseOrBrokenScenery() {
        val geometry = ClockDepthGeometry { x, _ -> if (x < .45f) .2f else .86f }
        val clearing = geometry.region(.02f, .12f, .3f, .4f)
        val edge = geometry.region(.25f, .12f, .5f, .4f)
        val near = geometry.region(.62f, .12f, .3f, .4f)
        assertTrue(clearing.openCost < edge.openCost && clearing.openCost < near.openCost)
        assertTrue(edge.surface.confidence < .15f && clearing.surface.confidence == 0f)
    }

    @Test fun ridgeSeparatesDigitsButSmoothSlopeAndOneSampleDoNot() {
        val ridge = ClockDepthGeometry { x, _ -> if (x in .36f..0.64f) .82f else .21f }
        val sample = ClockDepthGeometry { x, _ -> if (x in .49f..0.51f) .82f else .21f }
        val slope = ClockDepthGeometry { x, _ -> x }
        assertTrue(ridge.divider(.1f, .5f, .9f, .5f) > .9f)
        assertTrue(sample.divider(.1f, .5f, .9f, .5f) == 0f)
        assertTrue(slope.divider(.1f, .5f, .9f, .5f) == 0f)
    }
}
