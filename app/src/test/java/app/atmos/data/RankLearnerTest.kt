package app.atmos.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RankLearnerTest {
    private val defaults = floatArrayOf(0.34f, 0.29f, 0.16f, 0.12f, 0.27f, 0.18f, 0.30f)

    private fun cand(key: String, freq: Float) =
        RankLearner.Candidate(key, floatArrayOf(0f, 0f, 0f, freq, 0f, 0f, 0f), freq * defaults[3])

    @Test fun startsAsTheCountedOrder() {
        val l = RankLearner(defaults)
        val m = RankLearner.Moment(2, false, emptyList())
        val list = listOf(cand("a", 0.1f), cand("b", 0.4f), cand("c", 0.2f))
        assertEquals(listOf("b", "c", "a"), l.order(list, m) { it }.map { it.key })
    }

    @Test fun learnsAHabitTheCountsMissAndPromotesItself() {
        val l = RankLearner(defaults)
        // Seven apps; "mail" is used less overall, but always chosen in the morning.
        val offered = listOf("chat", "web", "music", "maps", "photos", "shop", "mail")
            .mapIndexed { i, k -> cand(k, 0.5f - i * 0.06f) }
        val morning = RankLearner.Moment(2, false, emptyList())
        val t0 = 1_700_000_000_000L
        repeat(80) { n -> l.learn("mail", offered, morning, t0 + n * 60_000L) }
        assertEquals("mail", l.order(offered, morning) { it }.first().key)
        assertTrue(l.learnedHits > l.countedHits)
        assertTrue(l.promoted)
        assertTrue(l.habits().any { it.first == "mail" && it.second == "p2" })
    }

    @Test fun staysOutUntilJudgedEnough() {
        val l = RankLearner(defaults)
        val offered = listOf(cand("a", 0.4f), cand("b", 0.1f))
        val m = RankLearner.Moment(4, true, listOf("car"))
        repeat(RankLearner.MIN_JUDGED - 1) { l.learn("b", offered, m, 1_700_000_000_000L) }
        assertFalse(l.promoted)
    }

    @Test fun survivesSaveAndLoad() {
        val l = RankLearner(defaults)
        val offered = listOf(cand("a", 0.4f), cand("b", 0.1f), cand("c", 0.2f))
        val m = RankLearner.Moment(1, false, emptyList())
        repeat(50) { l.learn("b", offered, m, 1_700_000_000_000L) }
        val copy = RankLearner(defaults).apply { load(l.toJson()) }
        assertEquals(l.order(offered, m) { it }.map { it.key }, copy.order(offered, m) { it }.map { it.key })
        assertEquals(l.judged, copy.judged)
    }
}
