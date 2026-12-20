package com.xenith.app.ui.mascot

import org.junit.Assert.assertEquals
import org.junit.Test

class MascotFormatterTest {
    @Test
    fun formatCountdownRoundsUpPartialSeconds() {
        assertEquals("23:00", MascotFormatter.formatCountdown(23 * 60_000L))
        assertEquals("00:01", MascotFormatter.formatCountdown(1L))
        assertEquals("00:01", MascotFormatter.formatCountdown(999L))
        assertEquals("00:02", MascotFormatter.formatCountdown(1_001L))
        assertEquals("00:00", MascotFormatter.formatCountdown(0L))
        assertEquals("00:00", MascotFormatter.formatCountdown(-500L))
    }

    @Test
    fun calculateProgressClampsBetweenZeroAndOne() {
        assertEquals(0f, MascotFormatter.calculateProgress(1_000L, 1_000L), 0.001f)
        assertEquals(0.5f, MascotFormatter.calculateProgress(500L, 1_000L), 0.001f)
        assertEquals(1f, MascotFormatter.calculateProgress(0L, 1_000L), 0.001f)
        assertEquals(0f, MascotFormatter.calculateProgress(500L, 0L), 0.001f)
    }
}
