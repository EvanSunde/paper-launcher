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

    @Test fun iconReflectionSettingsAreIndependentAndPersist() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = SettingsStore(ctx)
        store.update { it.copy(dockReflectiveIcons = false, dockIconReflection = 0.7f,
            drawerReflectiveIcons = true, drawerIconReflection = 0.3f) }
        val saved = SettingsStore(ctx).settings.value
        assertFalse(saved.dockReflectiveIcons)
        assertTrue(saved.drawerReflectiveIcons)
        assertEquals(0.7f, saved.dockIconReflection, 0.001f)
        assertEquals(0.3f, saved.drawerIconReflection, 0.001f)
        store.importJson(JSONObject(store.exportJson().toString()))
        assertEquals(saved, store.settings.value)
    }

    @Test fun clockReflectionToggleKeepsIntensityAndIsWrittenToPrefs() {
        val ctx = RuntimeEnvironment.getApplication()
        val glass = app.atmos.ui.clock.GlassClockSettings.of(ctx)
        glass.update { it.copy(reflection = 0.8f, reflective = false) }
        assertEquals(0f, glass.look.value.reflectionAmount, 0.001f)
        val disk = ctx.getSharedPreferences("clock_glass", android.content.Context.MODE_PRIVATE)
        assertFalse(disk.getBoolean("reflective", true))
        assertEquals(0.8f, disk.getFloat("reflection", 0f), 0.001f)
        glass.update { it.copy(reflective = true) }
        assertEquals(0.8f, glass.look.value.reflectionAmount, 0.001f)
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
