package app.atmos

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.atmos.data.IconBaseStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test fun searchOpensDrawerIconBaseAndDoesNotChangeDock() {
        compose.onNodeWithText("Find a setting").performTextInput("frosted drawer")
        compose.onNodeWithText("Drawer icon glass").performClick()
        compose.onNodeWithText("Drawer icon base").performScrollTo()
        // Icon bases are a segmented choice now: pick None inside the drawer's group only.
        compose.onNode(hasText("None") and hasAnyAncestor(hasTestTag("choice:Drawer icon base"))).performScrollTo().performClick()
        val settings = compose.activity.atmos.settings.settings.value
        assertEquals(IconBaseStyle.None, settings.drawerIconBaseStyle)
        assertNull(settings.dockIconBaseStyle)
    }

    @Test fun iconAutoContrastIsGlobalSearchableAndPersistent() {
        val store = compose.activity.atmos.settings
        val before = store.settings.value
        assertEquals(true, before.iconAutoContrast)
        compose.onNodeWithText("Find a setting").performTextInput("flicker")
        compose.onNodeWithText("Icon auto contrast").performClick()
        compose.onNodeWithText("Icon auto contrast").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(before.copy(iconAutoContrast = false), store.settings.value)
        assertEquals(false, app.atmos.data.SettingsStore(compose.activity).settings.value.iconAutoContrast)
        compose.onNodeWithText("Icon auto contrast").performClick()
        compose.waitForIdle()
        assertEquals(before, store.settings.value)
    }

    @Test fun liquidGlassSearchOpensTheStudioEntry() {
        compose.onNodeWithText("Find a setting").performTextInput("lit edge")
        compose.onNodeWithText("Liquid Glass clock").performClick()
        compose.onNodeWithText("Clock Studio").assertExists()
        compose.onNodeWithText("Open live clock editor").performScrollTo().assertExists()
    }
}
