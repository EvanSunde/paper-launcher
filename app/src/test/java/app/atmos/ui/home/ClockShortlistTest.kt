package app.atmos.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockShortlistTest {
    private data class Candidate(val rank: Int, val family: Int)

    @Test fun reservesQualityAndUsesRemainingBudgetForDistinctStyles() {
        val candidates = (0..55).map { Candidate(it, it / 9) }
        val shortlist = diverseShortlist(candidates.reversed(), 10, { it.rank.toFloat() }) { a, b -> a.family != b.family }
        assertEquals(10, shortlist.size)
        assertEquals(candidates.take(2), shortlist.take(2))
        assertEquals(7, shortlist.map { it.family }.distinct().size)
        assertEquals(shortlist, diverseShortlist(candidates, 10, { it.rank.toFloat() }) { a, b -> a.family != b.family })
    }

    @Test fun fallsBackWhenEveryProxyEstimateFails() {
        val candidates = listOf(1, 2, 3)
        assertEquals(listOf(1, 2), diverseShortlist(candidates, 2, { Float.POSITIVE_INFINITY }, { a, b -> a != b }))
        assertTrue(diverseShortlist(candidates, 0, { 0f }, { a, b -> a != b }).isEmpty())
    }
}
