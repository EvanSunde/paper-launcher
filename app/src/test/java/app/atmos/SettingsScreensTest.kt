package app.atmos

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Screenshots of every Settings page (tall canvas, so whole pages are visible) for design review. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h2400dp-xxhdpi")
class SettingsScreensTest {
    @get:Rule val compose = createAndroidComposeRule<SettingsActivity>()

    private fun shot(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/settings-screens/$name.png")
    }

    @Test fun allPages() {
        shot("00_overview")
        val pages = listOf("Clock Studio", "Wallpaper & Spatial", "Glass & effects", "Icons & Glass", "Motion & accessibility",
            "Home & Dock", "Drawer & Search", "Station", "Notifications", "AI", "Privacy and data")
        pages.forEachIndexed { i, title ->
            runCatching {
                val node = compose.onAllNodesWithText(title)[0]
                node.performScrollTo()
                node.performClick()
                compose.mainClock.advanceTimeBy(800)
                shot("%02d_%s".format(i + 1, title.replace(Regex("[^A-Za-z]+"), "_")))
                compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                compose.mainClock.advanceTimeBy(800)
            }.onFailure { println("settings page $title: ${it.message}") }
        }
        // Spatial depth is a sub-page of Wallpaper & Spatial.
        runCatching {
            compose.onAllNodesWithText("Wallpaper & Spatial")[0].performScrollTo().performClick()
            compose.mainClock.advanceTimeBy(800)
            compose.onAllNodesWithText("Spatial depth")[0].performClick()
            compose.mainClock.advanceTimeBy(800)
            shot("02b_Spatial_depth")
        }.onFailure { println("settings page Spatial depth: ${it.message}") }
    }
}
