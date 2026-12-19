package com.xenith.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Pure Kotlin parser for raw Android UsageStatsManager event streams.
 *
 * Supported event codes (mirroring `android.app.usage.UsageEvents.Event` constants):
 * - [EVENT_ACTIVITY_RESUMED] (1)
 * - [EVENT_ACTIVITY_PAUSED] (2)
 * - [EVENT_ACTIVITY_STOPPED] (23)
 * - [EVENT_DEVICE_SHUTDOWN] (26) — treated as a hard reset marker closing any open session
 */
object UsageEventParser {
    const val EVENT_ACTIVITY_RESUMED = 1
    const val EVENT_ACTIVITY_PAUSED = 2
    const val EVENT_ACTIVITY_STOPPED = 23
    const val EVENT_DEVICE_SHUTDOWN = 26

    data class RawUsageEvent(
        val packageName: String,
        val eventType: Int,
        val timestampMs: Long,
        val className: String? = null,
    )

    data class ActivePackageState(
        val packageName: String,
        val startedAtMs: Long,
    )

    data class ParsedUsageSession(
        val packageName: String,
        val startTimeMs: Long,
        val endTimeMs: Long,
        val closedByShutdown: Boolean = false,
    ) {
        val durationMs: Long get() = (endTimeMs - startTimeMs).coerceAtLeast(0L)
    }

    data class ParseResult(
        val sessions: List<ParsedUsageSession>,
        val carryoverActive: ActivePackageState?,
        val shutdownTimestampsMs: List<Long>,
    )

    data class DailySleepSegment(
        val date: LocalDate,
        val startTimeMs: Long,
        val endTimeMs: Long,
    ) {
        val durationMs: Long get() = (endTimeMs - startTimeMs).coerceAtLeast(0L)
    }

    /**
     * Parses a window of usage events with optional [initialActive] carryover from a prior window.
     *
     * Events are sorted by timestamp so out-of-order inputs produce deterministic sessions.
     * If [windowEndMs] is specified and an app remains active past the end of the window, it is
     * returned in [ParseResult.carryoverActive] with its original start time preserved so callers
     * can seamlessly track active packages across polling windows.
     */
    fun parse(
        events: List<RawUsageEvent>,
        initialActive: ActivePackageState? = null,
        windowEndMs: Long? = null,
        ignoredPackages: Set<String> = emptySet(),
    ): ParseResult {
        val sorted = events.sortedBy { it.timestampMs }
        val sessions = mutableListOf<ParsedUsageSession>()
        val shutdownTimestamps = mutableListOf<Long>()

        var current: ActivePackageState? = initialActive?.takeUnless { it.packageName in ignoredPackages }

        for (event in sorted) {
            if (event.eventType == EVENT_DEVICE_SHUTDOWN) {
                shutdownTimestamps.add(event.timestampMs)
                val open = current
                if (open != null) {
                    val endMs = event.timestampMs.coerceAtLeast(open.startedAtMs)
                    if (endMs > open.startedAtMs) {
                        sessions.add(
                            ParsedUsageSession(
                                packageName = open.packageName,
                                startTimeMs = open.startedAtMs,
                                endTimeMs = endMs,
                                closedByShutdown = true,
                            ),
                        )
                    }
                    current = null
                }
                continue
            }

            if (event.packageName in ignoredPackages) {
                // Moving into an ignored package doesn't emit a session for it;
                // if an untracked/ignored package resumes, close the previous tracked session.
                if (event.eventType == EVENT_ACTIVITY_RESUMED && current != null) {
                    val open = current
                    val endMs = event.timestampMs.coerceAtLeast(open.startedAtMs)
                    if (endMs > open.startedAtMs) {
                        sessions.add(
                            ParsedUsageSession(
                                packageName = open.packageName,
                                startTimeMs = open.startedAtMs,
                                endTimeMs = endMs,
                            ),
                        )
                    }
                    current = null
                }
                continue
            }

            when (event.eventType) {
                EVENT_ACTIVITY_RESUMED -> {
                    val open = current
                    if (open == null) {
                        current = ActivePackageState(event.packageName, event.timestampMs)
                    } else if (open.packageName != event.packageName) {
                        val endMs = event.timestampMs.coerceAtLeast(open.startedAtMs)
                        if (endMs > open.startedAtMs) {
                            sessions.add(
                                ParsedUsageSession(
                                    packageName = open.packageName,
                                    startTimeMs = open.startedAtMs,
                                    endTimeMs = endMs,
                                ),
                            )
                        }
                        current = ActivePackageState(event.packageName, event.timestampMs)
                    }
                }

                EVENT_ACTIVITY_PAUSED,
                EVENT_ACTIVITY_STOPPED -> {
                    val open = current
                    if (open != null && open.packageName == event.packageName) {
                        val endMs = event.timestampMs.coerceAtLeast(open.startedAtMs)
                        if (endMs > open.startedAtMs) {
                            sessions.add(
                                ParsedUsageSession(
                                    packageName = open.packageName,
                                    startTimeMs = open.startedAtMs,
                                    endTimeMs = endMs,
                                ),
                            )
                        }
                        current = null
                    }
                }
            }
        }

        // Preserve carryover if a package is still active at the end of this polling window.
        return ParseResult(
            sessions = sessions,
            carryoverActive = current,
            shutdownTimestampsMs = shutdownTimestamps,
        )
    }

    /**
     * Splits a sleep interval `[startTimeMs, endTimeMs)` across local midnight boundaries
     * in the given [zoneId]. Useful for attributing cross-midnight sleep windows to exact
     * calendar dates.
     */
    fun splitAcrossMidnight(
        startTimeMs: Long,
        endTimeMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<DailySleepSegment> {
        if (endTimeMs <= startTimeMs) return emptyList()

        val segments = mutableListOf<DailySleepSegment>()
        var cursorMs = startTimeMs

        while (cursorMs < endTimeMs) {
            val cursorDate = Instant.ofEpochMilli(cursorMs).atZone(zoneId).toLocalDate()
            val nextMidnightMs = cursorDate
                .plusDays(1)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()

            val segmentEndMs = minOf(endTimeMs, nextMidnightMs)
            if (segmentEndMs > cursorMs) {
                segments.add(
                    DailySleepSegment(
                        date = cursorDate,
                        startTimeMs = cursorMs,
                        endTimeMs = segmentEndMs,
                    ),
                )
            }
            // Guard against non-advancing cursor in pathological timezone transitions.
            if (segmentEndMs <= cursorMs) break
            cursorMs = segmentEndMs
        }

        return segments
    }
}
