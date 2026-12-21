package com.xenith.app.domain

import com.xenith.app.ui.mascot.MascotFormatter
import org.junit.Assert.assertEquals
import org.junit.Test

class RhythmConfigTest {
    @Test fun productionDefaultsStayFortyFiveTwentyThreeNinetyAndFive() {
        assertEquals(45L * 60_000L, RhythmConfig.PRODUCTION.activeLimitMs)
        assertEquals(23L * 60_000L, RhythmConfig.PRODUCTION.restDurationMs)
        assertEquals(90_000L, RhythmConfig.PRODUCTION.gracePeriodMs)
        assertEquals(5_000L, RhythmConfig.PRODUCTION.overrideHoldDurationMs)
    }

    @Test fun fastPresetHasFifteenSecondActiveAndThirtySecondRest() {
        assertEquals(15_000L, RhythmConfig.FAST_TEST.activeLimitMs)
        assertEquals(30_000L, RhythmConfig.FAST_TEST.restDurationMs)
    }

    @Test fun countdownKeepsSecondsBelowOneMinute() {
        assertEquals("00:59", MascotFormatter.formatCountdown(59_000L))
        assertEquals("00:01", MascotFormatter.formatCountdown(1_000L))
        assertEquals("00:00", MascotFormatter.formatCountdown(0L))
    }
}
