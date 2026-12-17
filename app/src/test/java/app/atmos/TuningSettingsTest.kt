package app.atmos

import app.atmos.data.DrawerTintMode
import app.atmos.data.IconInkStyle
import app.atmos.data.SceneClockAnchor
import app.atmos.data.ClockCorrections
import app.atmos.data.ClockLayer
import app.atmos.wallpaper.SceneProfile
import app.atmos.data.IconBaseStyle
import app.atmos.ui.clock.GlassClockSettings
import app.atmos.ui.clock.WaterlineMode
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
    @Test fun iconMaterialsAndBottomDateSurviveATransfer() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = SettingsStore(ctx)
        store.update { it.copy(dockIconGlass = false, dockIconBaseStyle = IconBaseStyle.Lens,
            drawerIconBaseStyle = IconBaseStyle.None, bottomGlance = true, mediaArtTint = 0.4f) }
        val backup = JSONObject(store.exportJson().toString())
        val fresh = SettingsStore(ctx)
        fresh.importJson(backup)
        val s = fresh.settings.value
        assertTrue(s.bottomGlance)
        assertEquals(0.4f, s.mediaArtTint, 0.001f)
        assertEquals(1f, s.dockIconMaterial, 0.001f)
        assertEquals(0f, s.drawerIconMaterial, 0.001f)
    }

    @Test fun studioFinishCanBecomeDefaultWithoutChangingOtherPhotos() {
        val store = GlassClockSettings.of(RuntimeEnvironment.getApplication())
        val defaults = store.look.value
        store.saveStudio("first", defaults.copy(waterLens = 0.17f, reflection = 0.25f))
        store.saveStudio("second", defaults.copy(waterLens = 0.82f))
        assertEquals(0.17f, store.forPhoto("first", store.look.value).waterLens, 0.001f)
        store.saveStudio(null, defaults.copy(waterLens = 0.35f, waterlineMode = WaterlineMode.Hidden), "first")
        assertEquals(0.35f, store.forPhoto("first", store.look.value).waterLens, 0.001f)
        assertEquals(WaterlineMode.Hidden, store.forPhoto("first", store.look.value).waterlineMode)
        assertEquals(0.82f, store.forPhoto("second", store.look.value).waterLens, 0.001f)
    }

    @Test fun glassContrastAndWaterControlsSaveWithoutChangingOtherPhotos() {
        val store = GlassClockSettings.of(RuntimeEnvironment.getApplication())
        val defaults = store.look.value
        val styled = defaults.copy(autoContrast = false, contrast = 0.74f, waterGloss = 0.90f, waterMotion = 0.18f, waterDye = 0.24f)
        store.saveStudio("river", styled)
        assertEquals(styled, store.forPhoto("river", store.look.value))
        assertEquals(defaults, store.forPhoto("hill", store.look.value))
        store.saveStudio(null, styled.copy(contrast = 0.45f, waterGloss = 0.23f), "hill")
        assertEquals(styled, store.forPhoto("river", store.look.value))
        assertEquals(0.45f, store.forPhoto("hill", store.look.value).contrast, 0f)
        assertEquals(0.23f, store.look.value.waterGloss, 0f)
        assertFalse(store.look.value.autoContrast)
    }

    @Test fun fixedSymbolColorsDoNotForceLensBacking() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = SettingsStore(app)
        prefs.update { it.copy(dockIconInk = IconInkStyle.White, drawerIconInk = IconInkStyle.Black,
            drawerIconBaseStyle = IconBaseStyle.Lens, drawerLensDarkBacking = false) }
        val backup = JSONObject(prefs.exportJson().toString())
        prefs.importJson(JSONObject())
        prefs.importJson(backup)
        val recovered = SettingsStore(app).settings.value
        assertEquals(IconInkStyle.White, recovered.dockIconInk)
        assertEquals(IconInkStyle.Black, recovered.drawerIconInk)
        assertEquals(IconBaseStyle.Lens, recovered.drawerIconBaseStyle)
        assertFalse(recovered.drawerLensDarkBacking)
    }

    @Test fun depthAnchorsAndSplitLayersStaySeparateAcrossWallpaperBackups() {
        val store = ClockCorrections(RuntimeEnvironment.getApplication())
        fun photo(id: String) = SceneProfile(
            id = id, width = 64, height = 100, primary = 0xFF646464.toInt(), secondary = 0xFF646464.toInt(),
            tertiary = 0xFF646464.toInt(), colorHints = 0, brightness = FloatArray(72){0.4f},
            busyness = FloatArray(72){0.16f}, subject = FloatArray(72), subjectBox = null,
            lightSide = 0f, labels = emptyList(), aesthetic = 0.6f, segmented = true,
        )
        val near = photo("near")
        val other = photo("other")
        val anchor = SceneClockAnchor.of(0.58f, 0.31f, overlap = true)
        store.setGlobalSplitLayers(ClockLayer.Front, null)
        store.apply(near) { it.copy(sceneAnchor = anchor, splitHoursLayer = ClockLayer.Auto, splitMinutesLayer = ClockLayer.Subject) }
        val backup = JSONObject(store.export().toString())
        store.resetAll()
        store.import(backup)
        assertEquals(anchor, store.tweakFor(near).sceneAnchor)
        assertEquals(ClockLayer.Auto, store.tweakFor(near).splitHoursLayer)
        assertEquals(ClockLayer.Subject, store.tweakFor(near).splitMinutesLayer)
        assertNull(store.tweakFor(other).sceneAnchor)
        assertEquals(ClockLayer.Front, store.tweakFor(other).splitHoursLayer)
        assertNull(store.tweakFor(other).splitMinutesLayer)
    }

}
