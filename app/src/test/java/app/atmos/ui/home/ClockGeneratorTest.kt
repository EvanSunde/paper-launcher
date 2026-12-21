package app.atmos.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import app.atmos.data.ClockCorrections
import app.atmos.data.ClockLayer
import app.atmos.data.ClockMode
import app.atmos.data.ClockTweak
import app.atmos.ui.clock.ClockArrangement
import app.atmos.ui.clock.ClockFace
import app.atmos.ui.clock.ClockStyle
import app.atmos.wallpaper.SceneProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ClockGeneratorTest {
    private val w = 480
    private val h = 960

    /** A bright sky over a dark peak: room for type above, a subject to tuck behind. */
    private fun mountain(): Pair<Bitmap, SceneProfile> {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.rgb(196, 220, 245), Color.rgb(150, 180, 220), Shader.TileMode.CLAMP)
        })
        val peak = Path().apply { moveTo(40f, h.toFloat()); lineTo(250f, 420f); lineTo(440f, h.toFloat()); close() }
        canvas.drawPath(peak, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(38, 44, 52) })
        val fine = FloatArray(24 * 48) { k ->
            val cx = (k % 24 + 0.5f) / 24f * w; val cy = (k / 24 + 0.5f) / 48f * h
            // Inside the triangle: below both flanks.
            val left = 420f + (cx - 250f) / (40f - 250f) * (h - 420f)
            val right = 420f + (cx - 250f) / (440f - 250f) * (h - 420f)
            if (cy >= 420f && cy >= left && cy >= right) 1f else 0f
        }
        val coarse = FloatArray(72) { k ->
            val c = k % 6; val r = k / 6
            var s = 0f
            for (y in r * 4 until r * 4 + 4) for (x in c * 4 until c * 4 + 4) s += fine[y * 24 + x]
            s / 16f
        }
        val profile = SceneProfile(
            id = "gen-test", width = w, height = h, primary = Color.rgb(196, 220, 245), secondary = Color.rgb(38, 44, 52),
            tertiary = Color.GRAY, colorHints = 0, brightness = FloatArray(72) { 0.5f }, busyness = FloatArray(72) { 0.05f },
            subject = coarse, subjectFine = fine, subjectBox = Rect(40, 420, 440, h),
            lightSide = 0.4f, labels = listOf("mountain" to 0.9f, "sky" to 0.7f), aesthetic = 0.6f, segmented = true,
        )
        return bitmap to profile
    }

    private fun input(bitmap: Bitmap, profile: SceneProfile) = ClockPlanner.Input(
        RuntimeEnvironment.getApplication(), SceneMaps.of(bitmap), profile, null, ClockMode.Balanced,
        ClockFace.Poster, ClockTweak(), depthAllowed = true, screenW = w.toFloat(), screenH = h.toFloat(),
        spPx = 2f, dp = 2f, safeTopPx = 60f,
    )

    @Test fun everyGeneratedClockPassesTheLegibilityBar() {
        val (bitmap, profile) = mountain()
        val list = ClockGenerator.generate(input(bitmap, profile), ClockFace.Poster)
        assertTrue("the generator composed nothing", list.isNotEmpty())
        list.forEach { g ->
            assertTrue("${g.style.label} reads at ${g.placement.contrast}", g.placement.contrast <= ClockPlanner.LEGIBLE)
            assertTrue(abs(g.style.appliedSkew) <= ClockStyle.MAX_SKEW && abs(g.style.appliedRotation) <= ClockStyle.MAX_ROTATION)
        }
        bitmap.recycle()
    }

    @Test fun regenerateStepsThroughDistinctStyles() {
        val (bitmap, profile) = mountain()
        val list = ClockGenerator.generate(input(bitmap, profile), ClockFace.Poster)
        assertTrue("expected several good compositions, got ${list.size}", list.size >= 2)
        for (i in list.indices) for (j in i + 1 until list.size) {
            assertTrue("${list[i].style} vs ${list[j].style}", ClockGenerator.distinct(list[i], list[j]))
        }
        // The best design comes first; the rest are a plan of visibly different ones.
        assertTrue(list.drop(1).all { list.first().score <= it.score + 1e-4f })
        bitmap.recycle()
    }

    @Test fun aChosenMaterialVariesOnlyTheType() {
        val (bitmap, profile) = mountain()
        val list = ClockGenerator.generate(input(bitmap, profile), ClockFace.Poster, fixed = ClockFace.Outline)
        assertTrue(list.isNotEmpty())
        assertTrue(list.all { it.style.material == ClockFace.Outline })
        bitmap.recycle()
    }

    @Test fun samplingIsSeededAndLeansOnTheScene() {
        val (bitmap, profile) = mountain()
        val inp = input(bitmap, profile)
        val traits = ClockGenerator.traits(inp)
        val moods = ClockGenerator.tendencies(traits, ClockFace.Poster)
        assertEquals(ClockMood.Mountain, moods.maxByOrNull { it.value }?.key)
        val intent = DesignIntent.of(traits, null, ClockMode.Balanced, ClockFace.Poster)
        // A mountain asks for heavy, large type.
        assertTrue("weight ${intent.weight}", intent.weight > 0.3f)
        val a = ClockGenerator.sample(42, traits, intent, ClockMode.Balanced, ClockFace.Poster, null, ClockComposeLayout.Crown, ClockFace.Poster)
        assertEquals(a, ClockGenerator.sample(42, traits, intent, ClockMode.Balanced, ClockFace.Poster, null, ClockComposeLayout.Crown, ClockFace.Poster))
        // Materials that need something the photo lacks are never offered.
        assertTrue(!ClockGenerator.allowed(ClockFace.Lane, traits, ClockFace.Poster, intent))
        assertTrue(!ClockGenerator.allowed(ClockFace.Board, traits, ClockFace.Poster, intent))
        bitmap.recycle()
    }

    @Test fun dominantLinesAreRead() {
        val stripes = FloatArray(64 * 64) { i -> if ((i % 64) / 4 % 2 == 0) 0.9f else 0.05f }
        val upright = SceneMaps.lines(stripes, 64, 64)
        assertTrue("vertical share ${upright.vertical}", upright.vertical > 0.6f)
        val bands = FloatArray(64 * 64) { i -> if ((i / 64) / 4 % 2 == 0) 0.9f else 0.05f }
        val level = SceneMaps.lines(bands, 64, 64)
        assertTrue("level share ${level.level}", level.level > 0.6f)
        assertTrue(abs(level.angle) < 0.2f)
    }

    @Test fun aLockedCompositionRoundTripsThroughStorage() {
        val (bitmap, profile) = mountain()
        bitmap.recycle()
        val style = ClockStyle(seed = 7, material = ClockFace.Glass, weight = 640, width = 52f, figureHeight = 780, tracking = -0.01f,
            size = 1.2f, arrangement = ClockArrangement.Stacked, skew = 0.05f, rotation = -2f, gradient = 0.6f, opacity = 0.9f,
            shadowAngle = 2f, shadow = 0.5f, outline = 0.02f, depth = true, hoursLayer = ClockLayer.Middle, minutesLayer = ClockLayer.Near, mood = "Forest")
        val placement = ClockPlacement(0.21f, 0.4f, false, 0.9f, null,
            SplitPlan(PartAt(0.1f, 0.2f, 1.1f, behind = true, ink = InkPlan(true, 0.2f, 210f, 0.05f)), PartAt(0.5f, 0.4f, 1f, ink = InkPlan(false, 0.1f))),
            ink = InkPlan(true, 0.3f), surface = SpatialClockSurface(0.1f, -0.2f, 0.7f), rawScale = 1.0f, quality = 0.4f, contrast = 0.12f)
        val composition = ClockComposition(ClockFace.Glass, style, ClockMode.Expressive, placement)
        val context = RuntimeEnvironment.getApplication()
        ClockCorrections(context).setLock(profile, composition.toJson())
        // A fresh store reads the file back, as after a restart.
        val reloaded = ClockCorrections(context)
        assertTrue(reloaded.isLocked(profile.id))
        assertEquals(composition, ClockComposition.fromJson(reloaded.lockFor(profile)))
        reloaded.setLock(profile, null)
        assertNull(ClockCorrections(context).lockFor(profile))
        // Backups carry locks too.
        val store = ClockCorrections(context).apply { setLock(profile, composition.toJson()) }
        val copy = ClockCorrections(context).apply { import(store.export()) }
        assertNotNull(ClockComposition.fromJson(copy.lockFor(profile)))
    }

}
