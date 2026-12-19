package com.xenith.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class SleepAdherenceCalculatorTest {
    private val zone = ZoneId.of("UTC")
    private val targetCrossMidnight = SleepAdherenceCalculator.TargetSleepWindow(
        startMinuteOfDay = 23 * 60, // 23:00
        endMinuteOfDay = 7 * 60, // 07:00
    )

    @Test
    fun exactCrossMidnightMatchScores100() {
        val start = LocalDateTime.of(2026, 12, 19, 23, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2026, 12, 20, 7, 0).atZone(zone).toInstant().toEpochMilli()

        val result = SleepAdherenceCalculator.calculate(
            target = targetCrossMidnight,
            actual = SleepAdherenceCalculator.ActualSleepRecord(start, end),
            zoneId = zone,
        )

        assertEquals(100, result.score)
        assertEquals(1.0, result.overlapRatio, 0.001)
        assertEquals(0, result.bedtimeDeviationMinutes)
        assertEquals(0, result.wakeDeviationMinutes)
    }

    @Test
    fun lateBedtimeReducesOverlapAndScore() {
        val start = LocalDateTime.of(2026, 12, 20, 1, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2026, 12, 20, 7, 0).atZone(zone).toInstant().toEpochMilli()

        val result = SleepAdherenceCalculator.calculate(
            target = targetCrossMidnight,
            actual = SleepAdherenceCalculator.ActualSleepRecord(start, end),
            zoneId = zone,
        )

        assertEquals(0.75, result.overlapRatio, 0.001)
        assertEquals(120, result.bedtimeDeviationMinutes)
        assertEquals(0, result.wakeDeviationMinutes)
        assertTrue(result.score in 50..85)
    }

    @Test
    fun zeroDurationReturnsZeroScore() {
        val now = LocalDateTime.of(2026, 12, 20, 2, 0).atZone(zone).toInstant().toEpochMilli()
        val result = SleepAdherenceCalculator.calculate(
            target = targetCrossMidnight,
            actual = SleepAdherenceCalculator.ActualSleepRecord(now, now),
            zoneId = zone,
        )

        assertEquals(0, result.score)
        assertEquals(0.0, result.overlapRatio, 0.001)
    }

    @Test
    fun isInsideWindowHandlesCrossMidnightBoundaries() {
        val insideLate = LocalDateTime.of(2026, 12, 19, 23, 30).atZone(zone).toInstant().toEpochMilli()
        val insideEarly = LocalDateTime.of(2026, 12, 20, 6, 59).atZone(zone).toInstant().toEpochMilli()
        val outsideDay = LocalDateTime.of(2026, 12, 20, 12, 0).atZone(zone).toInstant().toEpochMilli()
        val outsideEnd = LocalDateTime.of(2026, 12, 20, 7, 0).atZone(zone).toInstant().toEpochMilli()

        assertTrue(SleepAdherenceCalculator.isInsideWindow(insideLate, targetCrossMidnight, zone))
        assertTrue(SleepAdherenceCalculator.isInsideWindow(insideEarly, targetCrossMidnight, zone))
        assertFalse(SleepAdherenceCalculator.isInsideWindow(outsideEnd, targetCrossMidnight, zone))
        assertFalse(SleepAdherenceCalculator.isInsideWindow(outsideDay, targetCrossMidnight, zone))
    }
}
