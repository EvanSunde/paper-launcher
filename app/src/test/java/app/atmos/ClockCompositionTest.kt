package app.atmos

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import app.atmos.data.ClockMode
import app.atmos.data.ClockTweak
import app.atmos.ui.clock.ClockFace
import app.atmos.ui.home.ClockPlacement
import app.atmos.ui.home.SceneMaps
import app.atmos.wallpaper.SceneProfile
import app.atmos.ui.home.ClockPlanner
import app.atmos.ui.home.InkPlan
import app.atmos.ui.home.PartAt
import app.atmos.ui.home.SplitPlan
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ClockCompositionTest {
    @Test fun slightOcclusionLeavesTheNumeralBehindTheSubject() {
        assertTrue(ClockPlanner.allowsOcclusion(loss = 0.14f, upper = 0.24f, lower = 0.06f))
    }

    @Test fun aHiddenHalfRejectsTheArrangementEvenWhenTotalInkIsSafe() {
        assertFalse(ClockPlanner.allowsOcclusion(loss = 0.29f, upper = 0.65f, lower = 0.02f))
        assertFalse(ClockPlanner.allowsOcclusion(loss = 0.40f, upper = 0.40f, lower = 0.40f))
    }

    @Test fun oneClockPartCanRequestTheForegroundSubjectIndependently() {
        val hours = PartAt(0.16f, 0.20f, 1f, behind = true, ink = InkPlan(true, 0.2f))
        val minutes = PartAt(0.47f, 0.38f, 0.9f, ink = InkPlan(false, 0.1f))
        val split = ClockPlacement(0.2f, 0.5f, false, 1f, null, SplitPlan(hours, minutes))
        assertTrue(split.hasOcclusion)
        assertFalse(split.copy(split = SplitPlan(hours.copy(behind = false), minutes)).hasOcclusion)
    }

    @Test fun fixedPlacementClampsToTheInsetAndChoosesReadableInk() {
        assertTrue(layoutOn(Color.BLACK, subjectCoversScreen = false).ink?.light == true)
        val bright = layoutOn(Color.WHITE, subjectCoversScreen = false)
        assertFalse(bright.ink?.light ?: true)
        assertTrue(bright.y >= 160f / 960f)
    }

    @Test fun aWallpaperFilledByTheSubjectCannotHideTheWholeClock() {
        assertFalse(layoutOn(Color.BLACK, subjectCoversScreen = true).hasOcclusion)
    }

    private fun layoutOn(color: Int, subjectCoversScreen: Boolean): ClockPlacement {
        val bitmap = Bitmap.createBitmap(480, 960, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        val cover = if (subjectCoversScreen) 1f else 0f
        val profile = SceneProfile(
            id = "clock-test", width = 480, height = 960, primary = color, secondary = color, tertiary = color,
            colorHints = 0, brightness = FloatArray(72), busyness = FloatArray(72),
            subject = FloatArray(72) { cover }, subjectFine = FloatArray(24 * 48) { cover },
            subjectBox = if (subjectCoversScreen) Rect(0, 0, 480, 960) else null,
            lightSide = 0f, labels = emptyList(), aesthetic = 0.5f, segmented = true,
        )
        val input = ClockPlanner.Input(
            RuntimeEnvironment.getApplication(), SceneMaps.of(bitmap), profile, null, ClockMode.Balanced,
            ClockFace.Poster, ClockTweak(y = 0.03f, x = 0.5f), depthAllowed = true,
            screenW = 480f, screenH = 960f, spPx = 2f, dp = 2f, safeTopPx = 160f,
        )
        return ClockPlanner.plan(input).also { bitmap.recycle() }
    }
}
