package app.atmos.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import app.atmos.data.ClockMode
import app.atmos.data.ClockTweak
import app.atmos.ui.clock.ClockFace
import app.atmos.wallpaper.SceneProfile
import app.atmos.wallpaper.SceneSemantics
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * The measurements that showed the generator was too conservative, kept as a guard: over several kinds of
 * picture, the winning designs and the first Regenerate steps must actually differ.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ClockVarietyTest {
    private val w = 480
    private val h = 960

    private class Scene(val name: String, val bitmap: Bitmap, val profile: SceneProfile, val semantics: SceneSemantics? = null)

    private fun paint(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c }
    private fun gradient(top: Int, bottom: Int) = Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP) }

    private fun profile(id: String, primary: Int, box: Rect?, fine: FloatArray, labels: List<Pair<String, Float>>) = SceneProfile(
        id = id, width = w, height = h, primary = primary, secondary = Color.DKGRAY, tertiary = Color.GRAY, colorHints = 0,
        brightness = FloatArray(72) { 0.5f }, busyness = FloatArray(72) { 0.05f },
        subject = FloatArray(72) { k -> val c = k % 6; val r = k / 6; var s = 0f
            for (y in r * 4 until r * 4 + 4) for (x in c * 4 until c * 4 + 4) s += fine.getOrElse(y * 24 + x) { 0f }; s / 16f },
        subjectFine = fine, subjectBox = box, lightSide = 0.3f, labels = labels, aesthetic = 0.6f, segmented = true,
    )

    private fun mask(box: Rect?): FloatArray = FloatArray(24 * 48) { k ->
        if (box == null) 0f else { val cx = (k % 24 + 0.5f) / 24f * w; val cy = (k / 24 + 0.5f) / 48f * h; if (box.contains(cx.toInt(), cy.toInt())) 1f else 0f }
    }

    private fun scenes(): List<Scene> {
        fun make(name: String, draw: (Canvas) -> Unit, primary: Int, box: Rect?, labels: List<Pair<String, Float>>, sem: Map<String, Float>? = null): Scene {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); draw(Canvas(b))
            return Scene(name, b, profile(name, primary, box, mask(box), labels), sem?.let { SceneSemantics(name, it) })
        }
        return listOf(
            make("mountain", { c ->
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gradient(Color.rgb(196, 220, 245), Color.rgb(150, 180, 220)))
                c.drawPath(Path().apply { moveTo(40f, h.toFloat()); lineTo(250f, 420f); lineTo(440f, h.toFloat()); close() }, paint(Color.rgb(38, 44, 52)))
            }, Color.rgb(196, 220, 245), Rect(40, 420, 440, h), listOf("mountain" to 0.9f), mapOf("mountain" to 1f, "landscape" to 0.6f, "photo" to 1f, "calm" to 1f)),
            make("ocean", { c ->
                c.drawRect(0f, 0f, w.toFloat(), h * 0.45f, gradient(Color.rgb(250, 190, 150), Color.rgb(240, 150, 120)))
                c.drawRect(0f, h * 0.45f, w.toFloat(), h.toFloat(), gradient(Color.rgb(30, 70, 120), Color.rgb(10, 30, 60)))
            }, Color.rgb(30, 70, 120), null, listOf("sea" to 0.9f), mapOf("ocean" to 1f, "sunset" to 1f, "photo" to 1f, "calm" to 0.7f)),
            make("portrait", { c ->
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gradient(Color.rgb(220, 200, 240), Color.rgb(170, 150, 210)))
                c.drawOval(330f, 260f, 470f, 420f, paint(Color.rgb(250, 220, 200)))
                c.drawRect(300f, 420f, 480f, h.toFloat(), paint(Color.rgb(90, 70, 140)))
            }, Color.rgb(200, 180, 230), Rect(300, 260, 480, h), listOf("person" to 0.9f), mapOf("anime" to 1f, "portrait" to 1f, "pastel" to 1f, "dreamlike" to 1f)),
            make("city", { c ->
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gradient(Color.rgb(20, 20, 40), Color.rgb(5, 5, 15)))
                for (i in 0 until 8) c.drawRect(i * 60f + 8f, 300f + (i % 3) * 80f, i * 60f + 52f, h.toFloat(), paint(Color.rgb(40 + i * 8, 30, 70)))
            }, Color.rgb(60, 40, 120), null, listOf("city" to 0.9f), mapOf("city" to 1f, "night" to 1f, "neon" to 1f, "cyberpunk" to 0.8f)),
            make("minimal", { c -> c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint(Color.rgb(235, 228, 215))); c.drawCircle(240f, 600f, 70f, paint(Color.rgb(200, 90, 60))) },
                Color.rgb(235, 228, 215), null, listOf("art" to 0.8f), mapOf("minimal" to 1f, "graphic" to 1f, "calm" to 1f, "bright" to 1f)),
            make("forest", { c ->
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gradient(Color.rgb(150, 190, 150), Color.rgb(20, 50, 30)))
                for (i in 0 until 7) c.drawRect(i * 70f + 20f, 0f, i * 70f + 34f, h.toFloat(), paint(Color.rgb(30, 45, 30)))
            }, Color.rgb(60, 100, 60), null, listOf("forest" to 0.9f), mapOf("forest" to 1f, "fog" to 0.6f, "moody" to 0.8f)),
        )
    }

    private fun input(s: Scene) = ClockPlanner.Input(
        RuntimeEnvironment.getApplication(), SceneMaps.of(s.bitmap), s.profile, null, ClockMode.Balanced,
        ClockFace.Poster, ClockTweak(), depthAllowed = true, screenW = w.toFloat(), screenH = h.toFloat(), spPx = 2f, dp = 2f, safeTopPx = 60f,
    )

    @Test fun designsDifferAcrossPicturesAndAcrossRegenerate() {
        val winners = ArrayList<ClockGenerator.Generated>()
        var spreadOk = 0
        var layoutsOk = 0
        for (s in scenes()) {
            val list = ClockGenerator.generate(input(s), ClockFace.Poster, count = 40, budgetMs = 0, semantics = s.semantics)
            assertTrue("${s.name}: nothing composed", list.isNotEmpty())
            winners += list.first()
            val first5 = list.take(5)
            val layouts = first5.map { it.style.layout }.toSet()
            val materials = first5.map { it.style.material }.toSet()
            val ys = first5.map { it.placement.split?.let { p -> (p.hours.y + p.minutes.y) / 2f } ?: it.placement.y }
            val ySpread = ys.max() - ys.min()
            println("VARIETY ${s.name}: ${first5.joinToString(" | ") { "${it.style.layout}/${it.style.material}/${it.style.weight}/y=${"%.2f".format(it.placement.y)}" }}")
            if (layouts.size >= 3) layoutsOk++
            assertTrue("${s.name}: first 5 use only $materials", materials.size >= 2)
            if (ySpread >= 0.15f) spreadOk++
            for (i in first5.indices) for (j in i + 1 until first5.size) assertTrue("${s.name}: steps $i and $j look alike", ClockGenerator.distinct(first5[i], first5[j]))
        }
        val faces = winners.map { it.style.material }.toSet()
        val tops = winners.count { it.placement.y < 0.15f && it.placement.split == null }
        println("VARIETY winners ${winners.map { "${it.style.layout}/${it.style.material}" }} spreadOk=$spreadOk")
        assertTrue("winning faces only $faces", faces.size >= 3)
        assertTrue("$tops of ${winners.size} winners pinned to the top", tops <= winners.size / 2)
        assertTrue("vertical exploration in only $spreadOk pictures", spreadOk >= 4)
        // Where the picture allows it (a forest of trunks may not), the first steps cover three layouts.
        assertTrue("three layouts in only $layoutsOk pictures", layoutsOk >= 5)
    }

    @Test fun understandingChangesTheBrief() {
        val s = scenes()[2]
        val t = ClockGenerator.traits(input(s))
        val plain = DesignIntent.of(t, null, ClockMode.Balanced, ClockFace.Poster)
        val read = DesignIntent.of(t, s.semantics, ClockMode.Balanced, ClockFace.Poster)
        // An anime portrait reads as delicate and soft: thin, soft, more see-through, explored subject-first.
        assertTrue(read.weight <= -0.5f)
        assertTrue(read.softness > plain.softness + 0.2f)
        assertTrue(read.translucency > plain.translucency + 0.2f)
        assertTrue(read.axes.first() == ExploreAxis.Subject)
        assertTrue(abs(read.adventure - plain.adventure) > 0.1f)
    }

    @Test fun fallbackReadsTheImageWithoutLabelsOrADownload() {
        val photos = scenes()
        val choices = photos.map { scene ->
            val base = ClockPlanner.Input(RuntimeEnvironment.getApplication(), SceneMaps.of(scene.bitmap), scene.profile.copy(
                labels = emptyList(), subjectBox = null, subject = FloatArray(0), subjectFine = FloatArray(0),
            ), null, ClockMode.Balanced, ClockFace.Poster, ClockTweak(), depthAllowed = false,
                screenW = w.toFloat(), screenH = h.toFloat(), spPx = 2f, dp = 2f, safeTopPx = 60f)
            val best = ClockGenerator.generate(base, ClockFace.Poster, count = 24, budgetMs = 0).first()
            val final = ClockPlanner.plan(with(ClockGenerator) { base.with(best.style) })
            best.style.material to final.y
        }
        assertTrue("Only one kind of clock: $choices", choices.map { it.first }.distinct().size >= 3)
        assertTrue("All clocks at the top: $choices", choices.count { it.second > 0.15f } >= 2)
    }

    @Test fun anAutomaticFaceRetainsItsSceneEvidence() {
        val scene = scenes().first()
        val t = ClockGenerator.traits(input(scene))
        fun brief(concept: String) = DesignIntent.of(t, SceneSemantics(scene.profile.id, mapOf(concept to 1f)),
            ClockMode.Balanced, ClockFace.Glass)
        val rain = brief("rain")
        val plain = brief("photo")
        assertTrue(rain.materials.getValue(ClockFace.Glass) > plain.materials.getValue(ClockFace.Glass))
        assertTrue(brief("flowers").softness > plain.softness)
        assertTrue(brief("animal").weight < plain.weight)
        assertTrue(brief("car").tracking < plain.tracking)
        assertTrue(brief("monochrome").materials != plain.materials)
    }

    @Test fun exhaustedPoolDoesNotReturnARejectedStyle() {
        val base = input(scenes().first())
        val t = ClockGenerator.traits(base)
        val intent = DesignIntent.of(t, null, base.mode, ClockFace.Poster)
        val list = ClockGenerator.generate(base, ClockFace.Poster, count = 16, budgetMs = 0)
        assertTrue(list.isNotEmpty())
        assertTrue(ClockGenerator.order(list, intent, avoid = list).isEmpty())
        val next = ClockGenerator.generate(base, ClockFace.Poster, count = 16, budgetMs = 0, round = 1, avoid = list)
        assertTrue(next.isNotEmpty() && next.all { n -> list.all { ClockGenerator.distinct(it, n) } })
    }
}
