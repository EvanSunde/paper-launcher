package app.atmos.data

import org.junit.Assert.*
import org.junit.Test

class OnlineAppRankerTest {
    private fun vector(value: Float) = floatArrayOf(value, 0f, 0f, 0f, 0f, 0f, 0f)
    private val candidates = listOf(
        OnlineAppRanker.Candidate("baseline", 0.20f, vector(0f)),
        OnlineAppRanker.Candidate("preferred", 0.19f, vector(1f)),
    )

    @Test fun warmupAllowsShadowCorrectionButNotExperimentalOrderingByItself() {
        val model = OnlineAppRanker()
        repeat(45) { runImpression(model, it) }
        assertTrue(model.correction(vector(1f)) > 0f)
        assertFalse(model.hasOrderingEvidence())
        repeat(120) { runImpression(model, it + 45) }
        assertTrue(model.hasOrderingEvidence())
    }

    @Test fun orderingEvidenceRequiresBothMetricsAndCanFallAway() {
        val model = OnlineAppRanker()
        val neutral = OnlineAppRanker.Snapshot(List(7) { 0.25f }, 100, 100, 60.0, 60.0, 25, 25)
        assertTrue(model.restore(neutral))
        assertFalse(model.hasOrderingEvidence())
        assertTrue(model.restore(neutral.copy(candidateMrrSum = 65.0)))
        assertFalse(model.hasOrderingEvidence())
        assertTrue(model.restore(neutral.copy(candidateTop1 = 30)))
        assertFalse(model.hasOrderingEvidence())
        assertTrue(model.restore(neutral.copy(candidateMrrSum = 65.0, candidateTop1 = 30)))
        assertTrue(model.hasOrderingEvidence())
        assertTrue(model.restore(neutral.copy(candidateMrrSum = 58.0, candidateTop1 = 23)))
        assertFalse(model.hasOrderingEvidence())
    }

    @Test fun warmsUpThenLearnsAPreferenceWithinABoundedCorrection() {
        val model = OnlineAppRanker()
        repeat(39) { runImpression(model, it) }
        assertEquals(0f, model.correction(vector(1f)), 0f)
        repeat(120) { runImpression(model, it + 39) }
        assertTrue(model.correction(vector(1f)) in 0.011f..0.04f)
        assertEquals(0f, model.correction(vector(Float.NaN)), 0f)
        assertTrue(model.snapshot().candidateTop1 > model.snapshot().baselineTop1)
        assertEquals(0, model.snapshot().baselineTop1)
    }

    @Test fun clickThatCrossesWarmupIsStillScoredBeforeTraining() {
        val model = OnlineAppRanker()
        repeat(39) { runImpression(model, it) }
        val id = model.expose("dock", 39_000, candidates)
        candidates[1].features[0] = 0f
        assertTrue(model.accept("dock", "preferred", 39_005, id))
        assertEquals(40, model.snapshot().pairs)
        assertEquals(20.0, model.snapshot().candidateMrrSum, 0.0)
    }

    @Test fun rejectsStaleCrossSurfaceDuplicateAndSingletonFeedback() {
        val model = OnlineAppRanker()
        val id = model.expose("dock", 0, candidates)
        assertEquals(id, model.expose("dock", 119_000, candidates))
        assertFalse(model.accept("drawer", "preferred", 15, id))
        assertFalse(model.accept("dock", "preferred", 120_001, id))
        assertFalse(model.accept("dock", "preferred", 16, id))
        model.expose("drawer", 121_000, candidates.take(1))
        assertFalse(model.accept("drawer", "baseline", 121_001))
        assertEquals(0, model.snapshot().pairs)
        assertEquals(0, model.snapshot().evaluated)
    }

    @Test fun restoresOnlyValidAggregateStateAndClearsTransientExposures() {
        val model = OnlineAppRanker()
        repeat(80) { runImpression(model, it) }
        val trained = model.snapshot()
        model.expose("dock", 90_000, candidates)
        assertTrue(model.restore(trained))
        assertFalse(model.accept("dock", "preferred", 90_010))
        assertFalse(model.restore(trained.copy(weights = List(7) { Float.NaN })))
        assertEquals(trained, model.snapshot())
        model.reset()
        assertEquals(OnlineAppRanker().snapshot(), model.snapshot())
    }

    private fun runImpression(model: OnlineAppRanker, index: Int) {
        val now = index * 1_000L
        val id = model.expose("dock", now, candidates)
        assertTrue(model.accept("dock", "preferred", now + 5, id))
        assertFalse(model.accept("dock", "preferred", now + 10, id))
    }
}
