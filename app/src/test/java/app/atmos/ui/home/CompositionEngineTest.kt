package app.atmos.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import app.atmos.data.AtmosSettings
import app.atmos.data.IconPreset
import app.atmos.wallpaper.SceneSemantics
import app.atmos.wallpaper.WallpaperMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class CompositionEngineTest {
    @Test fun tensSlotsOnlyCheckNumeralsTheyCanShow() {
        assertEquals(2, ClockPlanner.tensLimit(0, 0, 4, 1)) // HH:MM, hour tens
        assertEquals(5, ClockPlanner.tensLimit(0, 2, 4, 1)) // HH:MM, minute tens
        assertEquals(2, ClockPlanner.tensLimit(0, 0, 2, 2)) // stacked, hour row
        assertEquals(5, ClockPlanner.tensLimit(1, 0, 2, 2)) // stacked, minute row
        assertEquals(5, ClockPlanner.tensLimit(0, 0, 2, 1)) // a split half may be either
    }

    @Test fun regionsReadTheirOwnPatch() {
        val b = Bitmap.createBitmap(240, 480, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRect(0f, 0f, 240f, 240f, Paint().apply { color = Color.rgb(235, 235, 240) })
        c.drawRect(0f, 240f, 240f, 480f, Paint().apply { color = Color.rgb(20, 40, 120) })
        val map = WallpaperMap("w", SceneMaps.of(b))
        val top = map.band(0f, 0.45f)
        val bottom = map.band(0.55f, 1f)
        assertTrue(top.isLight)
        assertTrue(!bottom.isLight)
        assertTrue("blue has colour", bottom.chroma > 0.05f)
        assertTrue(bottom.hue in 220f..300f)
        assertEquals(12, map.contour(12).size)
    }

    @Test fun semanticsLeanButDoNotDecide() {
        val moods = ClockMood.entries.associateWith { 0.3f }
        val leaned = ClockGenerator.blend(moods, SceneSemantics("w", mapOf("ocean" to 1f)))
        assertTrue(leaned.getValue(ClockMood.Ocean) > leaned.getValue(ClockMood.Forest))
        assertTrue(leaned.getValue(ClockMood.Ocean) <= 0.3f + 0.45f + 1e-4f)
        assertEquals(moods, ClockGenerator.blend(moods, null))
    }

    @Test fun iconPresetsRoundTrip() {
        val base = AtmosSettings()
        IconPreset.entries.forEach { p -> assertEquals(p, IconPreset.of(p.apply(base))) }
        assertNull(IconPreset.of(IconPreset.Original.apply(base).copy(glowSource = app.atmos.data.GlowSource.App)))
    }
}
