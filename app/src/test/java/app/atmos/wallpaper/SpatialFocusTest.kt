package app.atmos.wallpaper

import app.atmos.ui.home.windowDepthResponse
import app.atmos.ui.home.windowProjectionScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialFocusTest {
    @Test fun focalPlaneSelectsRelativeDepthRatherThanBlurringEverything() {
        val front = FocusPlane.Foreground
        val far = FocusPlane.Distance
        assertTrue(spatialFocusWeight(0.85f, front, 0.8f) > 0.7f)
        assertEquals(0f, spatialFocusWeight(0.12f, front, 0.8f), 0.0001f)
        assertTrue(spatialFocusWeight(0.12f, far, 0.8f) > 0.7f)
        assertEquals(0f, spatialFocusWeight(0.82f, front, 0f), 0.0001f)
        assertTrue(spatialFocusWeight(0.50f, FocusPlane.Middle, 1f) > spatialFocusWeight(0.50f, front, 1f))
    }

    @Test fun plateEndpointsAreTheActualBlurAndPhotoColors() {
        val blur = 0xFF8B6862.toInt()
        val photo = 0xFF15BCFE.toInt()
        assertEquals(blur, mixPhoto(blur, photo, 0f))
        assertEquals(photo, mixPhoto(blur, photo, 1f))
        val midpoint = mixPhoto(blur, photo, 0.5f)
        assertEquals(0xFF5092B0.toInt(), midpoint)
    }

    @Test fun windowCameraMovesDepthPlanesDifferentlyAndLimitsPerspective() {
        val foreground = windowDepthResponse(0.95f)
        val distance = windowDepthResponse(0.10f)
        assertTrue(foreground > 0.7f && distance < -0.3f)
        assertEquals(1f, windowProjectionScale(0f, foreground), 0.0001f)
        assertTrue(windowProjectionScale(0.03f, foreground) > 1f)
        assertTrue(windowProjectionScale(0.03f, distance) < 1f)
        assertTrue(windowProjectionScale(10f, foreground) < 1.05f)
    }
}
