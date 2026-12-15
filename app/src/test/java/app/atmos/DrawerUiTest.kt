package app.atmos

import android.content.ComponentName
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.github.takahirom.roborazzi.captureRoboImage
import app.atmos.data.AppEntry
import app.atmos.ui.LauncherController
import app.atmos.ui.LauncherRoot
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class DrawerUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun drawerKeepsOneSearchAndShowsNameMatchesBeforeWeb() {
        val context = compose.activity
        context.atmos.apps.setForPreview(listOf(
            AppEntry("demo/camera", "Camera", "demo.camera", ComponentName("demo.camera", "Main"),
                Process.myUserHandle(), false, 0L),
            AppEntry("demo/calendar", "Calendar", "demo.calendar", ComponentName("demo.calendar", "Main"),
                Process.myUserHandle(), false, 0L),
        ))
        val controller = LauncherController(context)
        compose.setContent { LauncherRoot(controller) }
        compose.onNodeWithTag("drawer-search").assertIsNotDisplayed()
        compose.onRoot().performTouchInput {
            swipeUp(startY = height * 0.84f, endY = height * 0.16f, durationMillis = 260L)
        }
        compose.mainClock.advanceTimeBy(1500)
        val search = compose.onNodeWithTag("drawer-search").assertIsDisplayed()
        compose.onNodeWithContentDescription("Drawer options").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/screens/drawer_library.png")
        search.performClick().performTextInput("camera")
        val app = compose.onNodeWithTag("drawer-match-demo/camera").fetchSemanticsNode().boundsInRoot
        val web = compose.onNodeWithText("Search the web for \"camera\"").fetchSemanticsNode().boundsInRoot
        assertTrue("Typed app matches belong above secondary web actions", app.bottom < web.top)
        compose.onRoot().captureRoboImage("build/screens/drawer_query.png")
        compose.onNodeWithContentDescription("Clear search").assertIsDisplayed().performClick()
        assertEquals("", compose.runOnIdle { controller.query })
    }
}
