package com.fountain.launcher.gate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReopenPauseTest {

    private val d = PauseDefaults(pauseSeconds = 30, windowMinutes = 1, grows = true, capSeconds = 300)
    private val now = 10_000_000L
    private val min = 60_000L

    @Test fun noHistory_noPause() =
        assertEquals(ReopenPause(0, 0, false), decideReopenPause(null, 3, null, null, d, now))

    @Test fun outsideWindow_noPause_keepsStreak() =
        assertEquals(ReopenPause(0, 2, false), decideReopenPause(now - 2 * min, 2, null, null, d, now))

    @Test fun overAnHour_resetsStreak() =
        assertEquals(ReopenPause(0, 0, false), decideReopenPause(now - 61 * min, 4, null, null, d, now))

    @Test fun firstReopen_isBasePause() =
        assertEquals(ReopenPause(30, 1, false), decideReopenPause(now - 30_000, 0, null, null, d, now))

    @Test fun growth_doublesPerPreviousReopen() =
        assertEquals(ReopenPause(120, 3, true), decideReopenPause(now - 30_000, 2, null, null, d, now))

    @Test fun growth_isCapped() =
        assertEquals(ReopenPause(300, 5, true), decideReopenPause(now - 30_000, 4, null, null, d, now))

    @Test fun baseAboveCap_neverShrinks() =
        assertEquals(ReopenPause(600, 2, false), decideReopenPause(now - 30_000, 1, 600, null, d, now))

    @Test fun growthOff_staysAtBase() =
        assertEquals(ReopenPause(30, 4, false), decideReopenPause(now - 30_000, 3, null, false, d, now))

    @Test fun overridePause_winsOverDefault() =
        assertEquals(15, decideReopenPause(now - 30_000, 0, 15, null, d.copy(pauseSeconds = 0), now).seconds)

    @Test fun pauseOff_stillCountsStreak() =
        assertEquals(ReopenPause(0, 2, false), decideReopenPause(now - 30_000, 1, 0, null, d, now))

    @Test fun clockBackwards_countsAsReopen() =
        assertEquals(ReopenPause(30, 1, false), decideReopenPause(now + 5 * min, 0, null, null, d, now))

    @Test fun hugeStreak_capsWithoutOverflow() =
        assertEquals(1200, decideReopenPause(now - 30_000, 1000, 600, true, d.copy(capSeconds = 1200), now).seconds)

    @Test fun countdownFormat() {
        assertEquals("5", formatCountdown(5))
        assertEquals("59", formatCountdown(59))
        assertEquals("1:00", formatCountdown(60))
        assertEquals("2:05", formatCountdown(125))
        assertEquals("10:00", formatCountdown(600))
    }

    @Test fun labels() {
        assertEquals("Off", pauseLabel(0))
        assertEquals("15 s", pauseLabel(15))
        assertEquals("1 min", pauseLabel(60))
        assertEquals("3 min", pauseLabel(180))
    }

    @Test fun summaries() {
        assertNull(ruleSummary(null, null))
        assertEquals("30 s pause, grows", ruleSummary(30, true))
        assertEquals("No pause", ruleSummary(0, null))
        assertEquals("Doesn't grow", ruleSummary(null, false))
    }
}
