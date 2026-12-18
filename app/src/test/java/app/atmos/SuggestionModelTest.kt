package app.atmos

import android.content.Context
import app.atmos.data.DockModel
import app.atmos.data.PredictionMode
import app.atmos.data.DockAlignment
import app.atmos.data.SettingsStore
import app.atmos.data.UsageModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SuggestionModelTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val now = 1_800_000_000_000L
    private lateinit var usage: UsageModel

    @Before fun setup() {
        val context: Context = RuntimeEnvironment.getApplication()
        context.filesDir.resolve("usage-model.json").delete()
        usage = UsageModel(context, scope)
        runBlocking { withTimeout(5_000) { usage.ready.first { it } } }
    }
    @After fun tearDown() { scope.cancel() }

    @Test fun comparingOnlyLearnsFromAnEligibleVisibleChoiceAndPersistsItsAggregate() {
        val keys = listOf("music", "browser", "unseen")
        repeat(4) { i ->
            usage.recordLaunch("music", now - 30_000L + i * 2_000L)
            usage.recordLaunch("browser", now - 29_000L + i * 2_000L)
        }
        fun rank(mode: PredictionMode) = usage.scores(keys, now, emptySet(), emptyMap(), predictionMode = mode).map { it.key }
        assertEquals(rank(PredictionMode.Standard), rank(PredictionMode.Compare))
        assertEquals(rank(PredictionMode.Standard), rank(PredictionMode.Experimental))
        assertFalse("unseen" in rank(PredictionMode.Experimental))
        val notVisible = usage.exposePrediction("drawer", listOf("browser", "unseen"), PredictionMode.Compare, emptySet(), now)
        assertEquals(null, notVisible)
        val first = usage.exposePrediction("dock", listOf("music", "browser"), PredictionMode.Compare, emptySet(), now)
        usage.recordLaunch("music", now + 1, acceptedPrediction = true, exposure = first)
        assertEquals(1, usage.rankingComparison().evaluated)
        val changedContext = usage.exposePrediction("drawer", listOf("music", "browser"), PredictionMode.Compare, setOf("car"), now + 2)
        usage.recordLaunch("browser", now + 3, setOf("headphones"), acceptedPrediction = true, exposure = changedContext)
        assertEquals(1, usage.rankingComparison().evaluated)
        val backup = usage.exportJson()
        usage.resetRankingComparison()
        assertEquals(0, usage.rankingComparison().evaluated)
        usage.importJson(backup)
        assertEquals(1, usage.rankingComparison().evaluated)
        usage.reset()
        assertEquals(0, usage.rankingComparison().evaluated)
    }

    @Test fun coldStartAndWeakHistoryDoNotPopulateSlots() {
        val installed = listOf("browser", "camera", "music")
        assertTrue(usage.rank(installed, now).isEmpty())
        usage.recordLaunch("music", now - 180L * 86_400_000L - 8L * 3_600_000L)
        assertTrue(usage.rank(installed, now).isEmpty())
        usage.recordLaunch("music", now - 30_000L)
        assertEquals(listOf("music"), usage.rank(installed, now))
    }

    @Test fun contextCanOutrankGlobalFrequency() {
        (1..6).forEach { i ->
            val t = now - (7 - i) * 3_600_000L
            usage.recordLaunch("browser", t - 2_400_000L)
            usage.recordLaunch("music", t, setOf("headphones"))
        }
        usage.recordLaunch("browser", now - 1_000)
        val candidates = listOf("browser", "music", "unseen")
        assertEquals("browser", usage.rank(candidates, now).first())
        assertEquals("music", usage.rank(candidates, now, setOf("headphones")).first())
        assertFalse("unseen" in usage.rank(candidates, now, setOf("headphones")))
    }

    @Test fun irrelevantLaunchDoesNotTrainWeightsButExplicitTapDoes() {
        val features = setOf("headphones")
        usage.recordLaunch("music", now - 20_000L, features)
        usage.recordLaunch("browser", now - 10_000L)
        val keys = listOf("music", "browser")
        usage.rank(keys, now, features).let(usage::shown)
        val before = usage.weightsDescription()
        usage.recordLaunch("unrelated", now + 1_000L, features)
        assertEquals(before, usage.weightsDescription())
        usage.rank(keys, now + 2_000L, features).let(usage::shown)
        usage.recordLaunch("music", now + 3_000L, features, acceptedPrediction = true)
        assertNotEquals(before, usage.weightsDescription())
    }

    @Test fun learnedSequenceExpiresWhenItsPriorAppIsNoLongerRecent() {
        repeat(4) { i ->
            val t = now - (5 - i) * 3_600_000L
            usage.recordLaunch("editor", t)
            usage.recordLaunch("files", t + 10_000L)
        }
        usage.recordLaunch("editor", now - 1_000L)
        val candidates = listOf("editor", "files")
        assertTrue(usage.scores(candidates, now, emptySet(), emptyMap()).single { it.key == "files" }.next > 0.5f)
        assertEquals(0f, usage.scores(candidates, now + 30 * 60_000L, emptySet(), emptyMap()).single { it.key == "files" }.next, 0f)
    }

    @Test fun learnedNotificationCueIsNotUsedWithoutAccessOrAfterHandling() {
        usage.keyForPackage = { it }
        repeat(4) { i ->
            val t = now - (4 - i) * 600_000L
            usage.noteNotification("mail", setOf("signin"), t)
            usage.recordLaunch("mail", t + 1_000L)
            usage.recordLaunch("authenticator", t + 10_000L)
        }
        usage.noteNotification("mail", setOf("signin"), now)
        val apps = listOf("authenticator", "mail")
        fun cue(time: Long, allowed: Boolean) =
            usage.scores(apps, time, emptySet(), emptyMap(), includeNotificationCues = allowed).single { it.key == "authenticator" }.cue
        assertTrue(cue(now + 500L, true) > 0.5f)
        assertEquals(0f, cue(now + 500L, false), 0f)
        usage.recordLaunch("authenticator", now + 20_000L)
        assertEquals(0f, cue(now + 21_000L, true), 0f)
    }

    @Test fun dockRightAlignsAndAlwaysPutsStrongestAtRight() {
        fun score(key: String, total: Float) =
            UsageModel.Score(key, total, 0f, 0f, 0f, 0f, 0f, null, 0f)
        val dock = DockModel(5)
        assertEquals(listOf(null, null, null, null, null), dock.refresh(emptyList()))
        assertEquals(listOf(null, null, null, "second", "first"), dock.refresh(listOf(score("first", 0.7f), score("second", 0.5f))))
        assertEquals(listOf(null, null, null, "first", "second"), dock.refresh(listOf(score("second", 0.8f), score("first", 0.5f))))
        val ranked = listOf(score("first", 0.9f), score("second", 0.7f), score("third", 0.5f))
        assertEquals(listOf(null, null, null, null, "first"), dock.refresh(ranked, maxApps = 1))
        assertEquals(listOf(null, null, null, "second", "first"), dock.refresh(ranked, maxApps = 2))

    }

    @Test fun dockPreferencesPersistAndSurviveExportImport() {
        val context: Context = RuntimeEnvironment.getApplication()
        val store = SettingsStore(context)
        assertEquals(DockAlignment.Centered, store.settings.value.dockAlignment)
        store.update { it.copy(dockAlignment = DockAlignment.Right, dockAppLimit = 2) }
        val exported = org.json.JSONObject(store.exportJson().toString())
        val reopened = SettingsStore(context)
        assertEquals(DockAlignment.Right, reopened.settings.value.dockAlignment)
        assertEquals(2, reopened.settings.value.dockAppLimit)
        reopened.importJson(exported)
        assertEquals(DockAlignment.Right, reopened.settings.value.dockAlignment)
        assertEquals(2, reopened.settings.value.dockAppLimit)
    }
}
