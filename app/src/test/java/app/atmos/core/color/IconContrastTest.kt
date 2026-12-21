package app.atmos.core.color

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class IconContrastTest {
    private val violet = Color(0xff9b7ace)
    private fun delta(c: Color, d: Color) = maxOf(abs(c.red - d.red), abs(c.green - d.green), abs(c.blue - d.blue))

    @Test fun grayscaleRampNeverInvertsOrDropsItsBacking() {
        for (lightSurface in listOf(true, false)) {
            val ramp = IconContrast(violet, lightSurface)
            val colors = (0..255).map { ramp.resolve(IconPatch(it / 255f, 0f, 0f, 0f)) }
            assertTrue(colors.map { it.ink }.distinct().size > 50)
            assertTrue(colors.all { (it.ink.luminance() < 0.2f) == lightSurface })
            colors.zipWithNext().forEach { (a, b) ->
                assertTrue(delta(a.ink, b.ink) < 0.016f)
                assertTrue(abs(a.tint - b.tint) < 0.01f)
                assertTrue(abs(a.support - b.support) < 0.01f)
                assertTrue(if (lightSurface) a.tint >= b.tint else a.tint <= b.tint)
            }
        }
    }

    @Test fun scrollingAndReversingOverStripesGivesSameToneAtSamePixel() {
        for ((cols, rows) in listOf(24 to 48, 6 to 12)) {
            val size = cols * rows
            val field = IconField(cols, rows, FloatArray(size) { if (it / cols % 5 < 2) 0f else 1f },
                FloatArray(size) { if (it / cols % 3 == 1) 1f else 0f },
                FloatArray(size) { 0.15f }, FloatArray(size) { if (it / cols % 4 < 2) 40f else 220f })
            val ramp = IconContrast(violet, false)
            fun at(y: Int) = ramp.resolve(field.sample(0.5f, y / 2400f, 0.13f, 0.06f))
            val down = (-60..2460).map { at(it) }
            assertEquals(down, (2460 downTo -60).map { at(it) }.reversed())
            down.zipWithNext().forEach { (a, b) ->
                assertTrue(delta(a.ink, b.ink) < 0.025f)
                assertTrue(delta(a.glow, b.glow) < 0.025f)
                assertTrue(abs(a.support - b.support) < 0.035f)
                assertTrue(abs(a.tint - b.tint) < 0.025f)
            }
        }
    }

    @Test fun twoIconsOnTheSameRowReadDifferentLocalLightAndHue() {
        val field = IconField(24, 48, FloatArray(1152) { if (it % 24 < 12) 0.1f else 0.95f },
            chroma = FloatArray(1152) { 0.13f }, hue = FloatArray(1152) { if (it % 24 < 12) 35f else 190f })
        val ramp = IconContrast(violet, false)
        fun at(x: Float) = ramp.resolve(field.sample(x, 0.5f, 0.12f, 0.055f))
        assertTrue(at(0.8f).tint > at(0.2f).tint + 0.5f)
        assertTrue(delta(at(0.2f).glow, at(0.8f).glow) > 0.1f)
        assertEquals(at(0.2f).tint, at(0.28f).tint, 0.001f)
    }
}
