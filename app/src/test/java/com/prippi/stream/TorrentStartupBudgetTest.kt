package com.prippi.stream

import org.junit.Assert.*
import org.junit.Test

class TorrentStartupBudgetTest {
    @Test fun activeStartupHasAnOverallDeadlineEvenWithSlowPieces() {
        val budget=TorrentStartupBudget(0)
        assertFalse(budget.tick(0,true))
        assertFalse(budget.tick(44_000,true))
        assertTrue(budget.tick(45_000,true))
    }
    @Test fun pausesAndResumeGapDoNotConsumeTheBudget() {
        val budget=TorrentStartupBudget(0)
        budget.tick(0,true);budget.tick(10_000,true)
        assertFalse(budget.tick(20_000,false))
        assertFalse(budget.tick(200_000,false))
        assertFalse(budget.tick(210_000,true))
        assertEquals(10_000L,budget.elapsedMs)
        assertFalse(budget.tick(244_000,true))
        assertTrue(budget.tick(245_000,true))
    }
}
