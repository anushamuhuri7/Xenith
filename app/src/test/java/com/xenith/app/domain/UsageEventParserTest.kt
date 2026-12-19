package com.xenith.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class UsageEventParserTest {
    @Test
    fun parsesResumePauseStopSequence() {
        val events = listOf(
            UsageEventParser.RawUsageEvent("com.app.a", UsageEventParser.EVENT_ACTIVITY_RESUMED, 1_000L),
            UsageEventParser.RawUsageEvent("com.app.a", UsageEventParser.EVENT_ACTIVITY_PAUSED, 61_000L),
            UsageEventParser.RawUsageEvent("com.app.b", UsageEventParser.EVENT_ACTIVITY_RESUMED, 70_000L),
            UsageEventParser.RawUsageEvent("com.app.b", UsageEventParser.EVENT_ACTIVITY_STOPPED, 190_000L),
        )

        val result = UsageEventParser.parse(events)

        assertEquals(2, result.sessions.size)
        assertEquals("com.app.a", result.sessions[0].packageName)
        assertEquals(60_000L, result.sessions[0].durationMs)
        assertEquals("com.app.b", result.sessions[1].packageName)
        assertEquals(120_000L, result.sessions[1].durationMs)
        assertNull(result.carryoverActive)
        assertTrue(result.shutdownTimestampsMs.isEmpty())
    }

    @Test
    fun deviceShutdownClosesActiveSessionAsResetMarker() {
        val events = listOf(
            UsageEventParser.RawUsageEvent("com.app.a", UsageEventParser.EVENT_ACTIVITY_RESUMED, 10_000L),
            UsageEventParser.RawUsageEvent("android", UsageEventParser.EVENT_DEVICE_SHUTDOWN, 50_000L),
        )

        val result = UsageEventParser.parse(events)

        assertEquals(1, result.sessions.size)
        assertEquals("com.app.a", result.sessions[0].packageName)
        assertEquals(40_000L, result.sessions[0].durationMs)
        assertTrue(result.sessions[0].closedByShutdown)
        assertEquals(listOf(50_000L), result.shutdownTimestampsMs)
        assertNull(result.carryoverActive)
    }

    @Test
    fun tracksActivePackageAcrossPollingWindows() {
        val window1 = listOf(
            UsageEventParser.RawUsageEvent("com.app.a", UsageEventParser.EVENT_ACTIVITY_RESUMED, 10_000L),
        )
        val firstResult = UsageEventParser.parse(window1, windowEndMs = 30_000L)
        assertTrue(firstResult.sessions.isEmpty())
        assertNotNull(firstResult.carryoverActive)
        assertEquals("com.app.a", firstResult.carryoverActive?.packageName)
        assertEquals(10_000L, firstResult.carryoverActive?.startedAtMs)

        // Second window closes the carried-over package when app B resumes.
        val window2 = listOf(
            UsageEventParser.RawUsageEvent("com.app.b", UsageEventParser.EVENT_ACTIVITY_RESUMED, 45_000L),
            UsageEventParser.RawUsageEvent("com.app.b", UsageEventParser.EVENT_ACTIVITY_PAUSED, 90_000L),
        )
        val secondResult = UsageEventParser.parse(
            events = window2,
            initialActive = firstResult.carryoverActive,
            windowEndMs = 100_000L,
        )

        assertEquals(2, secondResult.sessions.size)
        assertEquals("com.app.a", secondResult.sessions[0].packageName)
        assertEquals(10_000L, secondResult.sessions[0].startTimeMs)
        assertEquals(45_000L, secondResult.sessions[0].endTimeMs)
        assertEquals("com.app.b", secondResult.sessions[1].packageName)
        assertEquals(45_000L, secondResult.sessions[1].durationMs)
        assertNull(secondResult.carryoverActive)
    }

    @Test
    fun splitsCrossMidnightSleepWindowIntoPerDaySegments() {
        val zone = ZoneId.of("UTC")
        val start = LocalDateTime.of(2026, 12, 19, 23, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2026, 12, 20, 7, 0).atZone(zone).toInstant().toEpochMilli()

        val segments = UsageEventParser.splitAcrossMidnight(start, end, zone)

        assertEquals(2, segments.size)
        assertEquals(LocalDate.of(2026, 12, 19), segments[0].date)
        assertEquals(60 * 60_000L, segments[0].durationMs)
        assertEquals(LocalDate.of(2026, 12, 20), segments[1].date)
        assertEquals(7 * 60 * 60_000L, segments[1].durationMs)
    }

    @Test
    fun sameDaySleepWindowProducesSingleSegment() {
        val zone = ZoneId.of("UTC")
        val start = LocalDateTime.of(2026, 12, 20, 1, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDateTime.of(2026, 12, 20, 7, 30).atZone(zone).toInstant().toEpochMilli()

        val segments = UsageEventParser.splitAcrossMidnight(start, end, zone)

        assertEquals(1, segments.size)
        assertEquals(LocalDate.of(2026, 12, 20), segments[0].date)
        assertEquals(390 * 60_000L, segments[0].durationMs)
    }
}
