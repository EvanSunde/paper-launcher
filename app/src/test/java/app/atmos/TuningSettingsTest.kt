package app.atmos

import app.atmos.data.DrawerTintMode
import app.atmos.data.SettingsStore
import app.atmos.data.parseDrawerTintHex
import app.atmos.ui.home.dockCellSize
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TuningSettingsTest {
    @Test fun tintAndDockSettingsSurviveRestartAndBackupRestore() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = SettingsStore(ctx)
        store.update { it.copy(dockIconDp = 58, adaptiveDockSize = false, drawerTintMode = DrawerTintMode.Custom,
            drawerTintStrength = 0.35f, drawerTintColor = "5a819a", drawerShowNextUp = false, drawerReactiveGlass = false, clockInkTint = 0.45f) }
        val json = store.exportJson().toString()
        val reopened = SettingsStore(ctx)
        assertEquals(58, reopened.settings.value.dockIconDp)
        reopened.importJson(JSONObject())
        assertEquals(50, reopened.settings.value.dockIconDp)
        reopened.importJson(JSONObject(json))
        val restored = reopened.settings.value
        assertEquals(58, restored.dockIconDp)
        assertFalse(restored.adaptiveDockSize)
        assertEquals(DrawerTintMode.Custom, restored.drawerTintMode)
        assertEquals("#5A819A", restored.drawerTintColor)
        assertEquals(0.35f, restored.drawerTintStrength, 0.0001f)
        assertFalse(restored.drawerShowNextUp)
        assertFalse(restored.drawerReactiveGlass)
        assertEquals(0.45f, restored.clockInkTint, 0.0001f)
    }

    @Test fun frostedIconControlsPreserveDefaultsAndRememberEachStrengthIndependently() {
        val ctx = RuntimeEnvironment.getApplication()
        val s = SettingsStore(ctx)
        assertEquals(1f, s.settings.value.dockIconMaterial, 0.001f)
        assertEquals(1f, s.settings.value.drawerIconMaterial, 0.001f)
        s.update { it.copy(dockIconGlass = false, dockIconGlassStrength = 0.65f, drawerIconGlassStrength = 0.85f) }
        val restored = SettingsStore(ctx)
        assertEquals(0f, restored.settings.value.dockIconMaterial, 0.001f)
        assertEquals(0.85f, restored.settings.value.drawerIconMaterial, 0.001f)
        restored.update { it.copy(dockIconGlass = true) }
        assertEquals(0.65f, restored.settings.value.dockIconMaterial, 0.001f)
    }

    @Test fun hexInputRejectsInvalidOrTransparentColors() {
        assertEquals("#AABBCC", parseDrawerTintHex(" #aabbcc "))
        assertNull(parseDrawerTintHex("#88AABBCC"))
        assertNull(parseDrawerTintHex("#pink"))
    }

    @Test fun dockFitsFiveLargeChoicesOnNarrowScreens() {
        val cell = dockCellSize(320f, 5, 70)
        assertEquals(56f, cell, 0.001f)
        assertEquals(64f, dockCellSize(411f, 2, 50), 0.001f)
        assertTrue(5 * cell + 40 <= 320f)
    }
}
