package com.fountain.launcher.data

import com.fountain.launcher.gate.PauseDefaults
import org.junit.Assert.assertEquals
import org.junit.Test

class PauseDefaultsTest {

    @Test fun nothingStored_givesDefaults() =
        assertEquals(PauseDefaults(), readPauseDefaults(null, null, null, null, null))

    @Test fun legacyBreathingOn_becomesFiveSecondPause() =
        assertEquals(PauseDefaults(pauseSeconds = 5, windowMinutes = 1), readPauseDefaults(null, null, null, null, true))

    @Test fun legacyBreathingOff_staysOff() =
        assertEquals(PauseDefaults(), readPauseDefaults(null, null, null, null, false))

    @Test fun newKeys_winOverLegacy() =
        assertEquals(PauseDefaults(0, 5, true, 600), readPauseDefaults(0, 5, true, 600, true))
}
