package app.atmos.core.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow

class AdaptiveInkTest {
    /** sRGB grey level (0..255) to linear luminance. */
    private fun grey(v: Int): Float { val c = v / 255f; return (if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)) }
    private fun flat(v: Int) = grey(v).let { AdaptiveInk.Ground(it, it, it) }

    @Test fun sweepIsSmoothAndFlipsOncePerDirectionWithADeadZone() {
        val memory = arrayOf<Boolean?>(null)
        fun run(levels: IntProgression): List<AdaptiveInk.Ink> = levels.map { v ->
            AdaptiveInk.choose(flat(v), 280f, 0.08f, previous = memory[0]).also { memory[0] = it.light }
        }
        val up = run(0..255)
        val down = run(255 downTo 0)
        fun flips(l: List<AdaptiveInk.Ink>) = l.zipWithNext().count { (a, b) -> a.light != b.light }
        assertEquals(1, flips(up)); assertEquals(1, flips(down))
        val upAt = up.indexOfFirst { !it.light }; val downAt = 255 - down.indexOfFirst { it.light }
        assertTrue("dead zone: up flips at $upAt, down at $downAt", upAt - downAt >= 12)
        // Within a polarity, lightness and halo move in small steps only.
        for (l in listOf(up, down)) l.zipWithNext().filter { (a, b) -> a.light == b.light }.forEach { (a, b) ->
            assertTrue("lightness jump ${a.lightness} -> ${b.lightness}", abs(a.lightness - b.lightness) <= 0.012f)
            assertTrue("halo jump ${a.halo} -> ${b.halo}", abs(a.halo - b.halo) <= 0.08f)
        }
    }

    @Test fun theGreyRangeThatUsedToFlipStaysPut() {
        var prev: Boolean? = null
        val inks = (120..130).map { v -> AdaptiveInk.choose(flat(v), 0f, 0f, previous = prev).also { prev = it.light } }
        assertTrue(inks.all { it.light == inks.first().light })
    }

    @Test fun readableEverywhere() {
        for (v in 0..255 step 5) {
            val ink = AdaptiveInk.choose(flat(v), 0f, 0f)
            assertTrue("grey $v: contrast ${ink.contrast} halo ${ink.halo}", ink.contrast >= 4.5f || ink.halo >= 0.25f)
        }
    }

    @Test fun inkTakesTheColourOfAColourfulPatch() {
        val patch = AdaptiveInk.Ground(0.02f, 0.04f, 0.06f, hue = 30f, chroma = 0.14f)
        val ink = AdaptiveInk.choose(patch, accentHue = 280f, accentChroma = 0.08f)
        assertTrue(ink.light)
        // Pulled most of the way from the violet accent toward the patch's orange.
        val d = abs(((ink.hue - 30f + 540f) % 360f) - 180f)
        assertTrue("hue ${ink.hue}", d < 60f)
        assertTrue(ink.chroma > 0.03f)
    }

    @Test fun haloStaysContinuousAcrossBothPolarityChanges() {
        for (range in listOf(0..255, 255 downTo 0)) {
            var prev: AdaptiveInk.Ink? = null
            for (v in range) {
                val ink = AdaptiveInk.choose(flat(v), 285f, 0.08f, previous = prev?.light)
                prev?.let { assertTrue("Halo jump at $v", abs(ink.halo - it.halo) < 0.08f) }
                prev = ink
            }
        }
    }
}
