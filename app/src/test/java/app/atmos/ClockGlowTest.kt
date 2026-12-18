package app.atmos

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.Color
import app.atmos.core.color.OkLch
import app.atmos.data.SettingsStore
import app.atmos.ui.clock.ClockTone
import app.atmos.ui.clock.ClockVibrancy
import app.atmos.ui.clock.DigitAtlas
import app.atmos.ui.clock.FontSpec
import app.atmos.ui.clock.GlowAtlas
import app.atmos.ui.clock.SceneRead
import app.atmos.ui.clock.clockBloom
import app.atmos.ui.clock.clockGlowTint
import app.atmos.ui.clock.clockVibrancy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ClockGlowTest {
    /** Applies the colour matrix the paths without a runtime shader use. */
    private fun apply(v: ClockVibrancy, r: Float, g: Float, b: Float): FloatArray {
        val m = v.matrix().values
        return FloatArray(3) { i -> m[i * 5] * r + m[i * 5 + 1] * g + m[i * 5 + 2] * b + m[i * 5 + 4] / 255f }
    }

    @Test fun zeroVibrancyIsExactlyTheOldLook() {
        assertSame(ClockVibrancy.IDENTITY, clockVibrancy(0f, 0.2f))
        assertSame(ClockVibrancy.IDENTITY, clockVibrancy(Float.NaN, 0.2f))
        assertTrue(ClockVibrancy.IDENTITY.identity)
        val out = apply(ClockVibrancy.IDENTITY, 0.3f, 0.6f, 0.9f)
        assertEquals(0.3f, out[0], 1e-5f); assertEquals(0.6f, out[1], 1e-5f); assertEquals(0.9f, out[2], 1e-5f)
    }

    @Test fun vibrancyLiftsDarkPhotosMoreAndKeepsBrightOnesFromClipping() {
        val dark = clockVibrancy(0.5f, 0.12f)
        val bright = clockVibrancy(0.5f, 0.85f)
        assertTrue(dark.lift > bright.lift * 3f)
        assertTrue(dark.saturation > bright.saturation)
        assertTrue(dark.contrast > bright.contrast)
        // Grey through the glass on a dark photo comes out brighter; colour gets more saturated.
        val grey = apply(dark, 0.2f, 0.2f, 0.2f)
        assertTrue(grey[0] > 0.2f)
        val blue = apply(clockVibrancy(1f, 0.5f), 0.3f, 0.45f, 0.7f)
        assertTrue(blue[2] - blue[0] > 0.7f - 0.3f)
        // A bright highlight barely moves on a bright photo.
        val white = apply(bright, 0.95f, 0.95f, 0.95f)
        assertTrue(white[0] < 1.02f)
    }

    @Test fun glowColourFollowsTheWallpaperAndStaysNearlyWhiteOnNeutralPhotos() {
        val blue = clockGlowTint(ClockTone(0.3f, Color(0.15f, 0.35f, 0.85f), 0.3f), Color.Red)
        val lch = OkLch.from(blue)
        assertTrue(lch.l > 0.8)
        assertTrue(lch.c > 0.05)
        assertTrue(blue.blue > blue.red)
        val neutral = OkLch.from(clockGlowTint(ClockTone(0.5f, Color.Gray, 0.01f), Color(0xFFCC8844)))
        assertTrue(neutral.c < 0.04)
        assertEquals(0f, clockBloom(0f, 0.3f), 0f)
        assertTrue(clockBloom(1f, 0.1f) > clockBloom(1f, 0.9f))
    }

    @Test fun toneReadsTheRegionBehindTheClock() {
        val photo = Bitmap.createBitmap(108, 240, Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(android.graphics.Color.rgb(20, 24, 40))
            drawRect(0f, 120f, 108f, 240f, Paint().apply { color = android.graphics.Color.rgb(240, 200, 60) })
        }
        val read = SceneRead.of(photo)
        val top = need(read.toneIn(0.1f, 0.05f, 0.9f, 0.4f))
        val bottom = need(read.toneIn(0.1f, 0.6f, 0.9f, 0.95f))
        assertTrue(top.luma < 0.15f)
        assertTrue(bottom.luma > 0.6f)
        assertTrue(bottom.vivid.red > bottom.vivid.blue)
    }

    private fun <T> need(value: T?): T { assertNotNull(value); return value!! }

    @Test fun glowMasksAreMadeOncePerAtlasAndStayInsideTheGlyph() {
        val atlas = DigitAtlas.get(RuntimeEnvironment.getApplication(), FontSpec(800, 100f), 120f)
        val glow = GlowAtlas.of(atlas)
        assertSame(glow, GlowAtlas.of(atlas))
        val fill = atlas.fill.getValue('8')
        val bloom = glow.bloom.getValue('8')
        // The bloom has room to spread around the glyph and lines up with it.
        assertTrue(bloom.w > fill.w && bloom.h > fill.h)
        assertEquals(fill.dx - (bloom.w - fill.w) / 2f, bloom.dx, 1f)
        // The inner light is empty in the padding around the digit.
        val inner = glow.inner.getValue('8').image
        val px = IntArray(inner.width * inner.height)
        inner.readPixels(px)
        assertEquals(0, px[0] ushr 24)
        assertTrue(px.any { (it ushr 24) > 40 })
    }

    @Test fun trimDropsCachedMasksWithoutRecyclingTheActiveClock() {
        val spec = FontSpec(720, 100f)
        val atlas = DigitAtlas.get(RuntimeEnvironment.getApplication(), spec, 120f)
        val glow = GlowAtlas.of(atlas)
        assertSame(atlas, DigitAtlas.cached(spec, 120f))
        assertSame(glow, GlowAtlas.cached(atlas))
        DigitAtlas.trimMemory()
        assertEquals(null, DigitAtlas.cached(spec, 120f))
        assertEquals(null, GlowAtlas.cached(atlas))
        val image = glow.inner.getValue('8').image
        val pixels = IntArray(image.width * image.height)
        image.readPixels(pixels)
        assertTrue(pixels.any { (it ushr 24) > 40 })
    }

    @Test fun vibrancyAndGlowPersistAtTheEnd() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = SettingsStore(ctx)
        assertEquals(0.5f, store.settings.value.clockGlassVibrancy, 0f)
        assertEquals(0.5f, store.settings.value.clockGlassGlow, 0f)
        store.update { it.copy(clockGlassVibrancy = 0.8f, clockGlassGlow = 0f) }
        val reopened = SettingsStore(ctx).settings.value
        assertEquals(0.8f, reopened.clockGlassVibrancy, 0.0001f)
        assertEquals(0f, reopened.clockGlassGlow, 0f)
    }
}
