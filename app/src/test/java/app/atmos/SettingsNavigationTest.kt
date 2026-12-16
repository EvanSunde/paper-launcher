package app.atmos

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xxhdpi")
class SettingsNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<SettingsActivity>()

    @Test fun searchOpensDrawerGlassAndItsSwitchDoesNotChangeDock() {
        compose.onNodeWithText("Find a setting").performTextInput("frosted drawer")
        compose.onNodeWithText("Drawer icon glass").performClick()
        val drawer = compose.onNodeWithText("Wallpaper glass icons")
        drawer.performScrollTo().assertIsOn()
        drawer.performClick()
        drawer.assertIsOff()
        assertTrue(compose.activity.atmos.settings.settings.value.dockIconGlass)
    }

    @Test fun liquidGlassSearchFindsTheOriginalClockEdgeControl() {
        compose.onNodeWithText("Find a setting").performTextInput("lit edge")
        compose.onNodeWithText("Liquid Glass clock").performClick()
        val edge = compose.onNodeWithText("Lit edge")
        edge.performScrollTo().assertIsOn()
        edge.performClick()
        edge.assertIsOff()
    }
}
