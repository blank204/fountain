package com.fountain.launcher.gate

import com.fountain.launcher.data.SessionEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class ReopenHistoryTest {

    private val now = 10_000_000L

    private fun row(end: Long, active: Boolean, last: Long?, s: Int) = SessionEntity(
        packageName = "p",
        startEpochMs = 0,
        durationMs = 0,
        endEpochMs = end,
        active = active,
        lastUsedEpochMs = last,
        reopenStreak = s,
    )

    @Test fun noRow_noHistory() =
        assertEquals(ReopenHistory(null, 0), reopenHistoryOf(null, now))

    @Test fun endedRow_usesLastUsed() =
        assertEquals(ReopenHistory(now - 5_000, 2), reopenHistoryOf(row(end = now + 60_000, active = false, last = now - 5_000, s = 2), now))

    // A row from before the update, left early: its planned end is still in the future and
    // there is no record of when the user left. The first open after updating must not pause.
    @Test fun migratedEarlyLeave_hasNoLastUse() =
        assertEquals(ReopenHistory(null, 0), reopenHistoryOf(row(end = now + 60_000, active = false, last = null, s = 0), now))

    @Test fun migratedExpiredRow_usesEndTime() =
        assertEquals(ReopenHistory(now - 9_000, 0), reopenHistoryOf(row(end = now - 9_000, active = false, last = null, s = 0), now))

    @Test fun staleActiveRow_usesEndTime() =
        assertEquals(ReopenHistory(now - 1_000, 1), reopenHistoryOf(row(end = now - 1_000, active = true, last = null, s = 1), now))
}
