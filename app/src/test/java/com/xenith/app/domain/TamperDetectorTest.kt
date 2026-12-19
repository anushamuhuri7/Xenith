package com.xenith.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TamperDetectorTest {
    @Test
    fun normalProgressionProducesNoSignals() {
        val signals = TamperDetector.inspect(
            previousWallMs = 1_000_000L,
            previousElapsedMs = 10_000L,
            currentWallMs = 1_060_000L,
            currentElapsedMs = 70_000L,
        )
        assertTrue(signals.isEmpty())
    }

    @Test
    fun backwardWallClockJumpTriggersHighSeveritySignal() {
        val signals = TamperDetector.inspect(
            previousWallMs = 1_000_000L,
            previousElapsedMs = 10_000L,
            currentWallMs = 500_000L,
            currentElapsedMs = 70_000L,
        )
        assertEquals(1, signals.size)
        assertEquals(TamperDetector.SignalType.BACKWARD_WALL_CLOCK_JUMP, signals.first().type)
        assertEquals(TamperDetector.Severity.HIGH, signals.first().severity)
    }

    @Test
    fun forwardJumpTriggersHighSeveritySignal() {
        val signals = TamperDetector.inspect(
            previousWallMs = 1_000_000L,
            previousElapsedMs = 10_000L,
            currentWallMs = 1_000_000L + 30 * 60_000L,
            currentElapsedMs = 70_000L,
        )
        assertEquals(1, signals.size)
        assertEquals(TamperDetector.SignalType.FORWARD_WALL_CLOCK_JUMP, signals.first().type)
    }

    @Test
    fun monotonicResetWithoutShutdownIsFlagged() {
        val signals = TamperDetector.inspect(
            previousWallMs = 1_000_000L,
            previousElapsedMs = 500_000L,
            currentWallMs = 1_060_000L,
            currentElapsedMs = 5_000L,
            knownShutdownOccurred = false,
        )
        assertEquals(1, signals.size)
        assertEquals(TamperDetector.SignalType.MONOTONIC_RESET_WITHOUT_SHUTDOWN, signals.first().type)
    }

    @Test
    fun monotonicResetWithKnownShutdownIsAllowed() {
        val signals = TamperDetector.inspect(
            previousWallMs = 1_000_000L,
            previousElapsedMs = 500_000L,
            currentWallMs = 1_060_000L,
            currentElapsedMs = 5_000L,
            knownShutdownOccurred = true,
        )
        assertTrue(signals.isEmpty())
    }
}
