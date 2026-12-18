package app.atmos.ui.home

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import app.atmos.wallpaper.SceneGeometry
import app.atmos.wallpaper.SpatialMap
import app.atmos.wallpaper.SpatialScene
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpatialWarpRollTest {
    private fun warp(roll: Float?): SpatialWarp {
        val scene = SpatialScene(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888), SpatialMap(2, 2, ByteArray(4)), null)
        val geo = roll?.let { SceneGeometry(0.4f, it, 0f, 0f, -1f, 0f, 0) }
        return SpatialWarp(scene, 10f, { 0f }, geometry = geo)
    }

    @Test fun sidewaysTiltRunsAlongTheHorizon() {
        // Ground nearer on the right (roll > 0): the horizon rises to the right, so a sideways
        // tilt moves along (cos r, -sin r) in screen space (y down).
        val r = 0.2f
        val s = warp(r).nearShift(Offset(1f, 0f), reveal = 1f)
        assertEquals(10f * cos(r), s.x, 1e-3f)
        assertEquals(-10f * sin(r), s.y, 1e-3f)
    }

    @Test fun noGeometryLeavesTiltAsIs() {
        val s = warp(null).nearShift(Offset(1f, 0f), reveal = 1f)
        assertEquals(10f, s.x, 1e-4f)
        assertEquals(0f, s.y, 1e-4f)
    }
}
