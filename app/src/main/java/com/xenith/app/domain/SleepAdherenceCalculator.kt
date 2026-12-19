package com.xenith.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Evaluates actual sleep intervals against a target sleep window (including cross-midnight
 * schedules such as 23:00–07:00).
 */
object SleepAdherenceCalculator {
    data class TargetSleepWindow(
        val startMinuteOfDay: Int,
        val endMinuteOfDay: Int,
    ) {
        init {
            require(startMinuteOfDay in 0 until MINUTES_PER_DAY) { "startMinuteOfDay out of range" }
            require(endMinuteOfDay in 0 until MINUTES_PER_DAY) { "endMinuteOfDay out of range" }
            require(startMinuteOfDay != endMinuteOfDay) { "start and end must differ" }
        }

        val crossesMidnight: Boolean get() = endMinuteOfDay < startMinuteOfDay

        val targetDurationMinutes: Int
            get() = if (crossesMidnight) {
                (MINUTES_PER_DAY - startMinuteOfDay) + endMinuteOfDay
            } else {
                endMinuteOfDay - startMinuteOfDay
            }

        fun containsMinuteOfDay(minuteOfDay: Int): Boolean {
            val normalized = ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
            return if (crossesMidnight) {
                normalized >= startMinuteOfDay || normalized < endMinuteOfDay
            } else {
                normalized in startMinuteOfDay until endMinuteOfDay
            }
        }
    }

    data class ActualSleepRecord(
        val startTimeMs: Long,
        val endTimeMs: Long,
    ) {
        init {
            require(endTimeMs >= startTimeMs) { "endTimeMs must be >= startTimeMs" }
        }
    }

    data class Result(
        val score: Int,
        val overlapRatio: Double,
        val durationRatio: Double,
        val bedtimeDeviationMinutes: Int,
        val wakeDeviationMinutes: Int,
        val actualDurationMinutes: Int,
        val targetDurationMinutes: Int,
    )

    private const val MINUTES_PER_DAY = 24 * 60
    private const val GRACE_MINUTES = 15
    private const val PENALTY_PER_EXCESS_15_MIN = 2.0

    fun isInsideWindow(
        wallTimeMs: Long,
        window: TargetSleepWindow,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        val localTime = Instant.ofEpochMilli(wallTimeMs).atZone(zoneId).toLocalTime()
        val minuteOfDay = localTime.hour * 60 + localTime.minute
        return window.containsMinuteOfDay(minuteOfDay)
    }

    fun calculate(
        target: TargetSleepWindow,
        actual: ActualSleepRecord,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Result {
        val actualDurationMin = ((actual.endTimeMs - actual.startTimeMs) / 60_000L).toInt()
        val targetDurationMin = target.targetDurationMinutes

        if (actualDurationMin <= 0) {
            return Result(
                score = 0,
                overlapRatio = 0.0,
                durationRatio = 0.0,
                bedtimeDeviationMinutes = targetDurationMin,
                wakeDeviationMinutes = targetDurationMin,
                actualDurationMinutes = 0,
                targetDurationMinutes = targetDurationMin,
            )
        }

        val actualStartZoned = Instant.ofEpochMilli(actual.startTimeMs).atZone(zoneId)
        val anchorDate = resolveWindowStartDate(actualStartZoned.toLocalDate(), actualStartZoned.toLocalTime(), target)

        val targetStartMs = anchorDate
            .atTime(LocalTime.of(target.startMinuteOfDay / 60, target.startMinuteOfDay % 60))
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()

        val targetEndDate = if (target.crossesMidnight) anchorDate.plusDays(1) else anchorDate
        val targetEndMs = targetEndDate
            .atTime(LocalTime.of(target.endMinuteOfDay / 60, target.endMinuteOfDay % 60))
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()

        val overlapMs = (minOf(actual.endTimeMs, targetEndMs) - maxOf(actual.startTimeMs, targetStartMs))
            .coerceAtLeast(0L)
        val targetSpanMs = (targetEndMs - targetStartMs).coerceAtLeast(1L)

        val overlapRatio = (overlapMs.toDouble() / targetSpanMs.toDouble()).coerceIn(0.0, 1.0)
        val durationRatio = (actualDurationMin.toDouble() / targetDurationMin.toDouble()).coerceIn(0.0, 1.5)

        val bedtimeDevMin = ((actual.startTimeMs - targetStartMs) / 60_000L).toInt()
        val wakeDevMin = ((actual.endTimeMs - targetEndMs) / 60_000L).toInt()

        val overlapPoints = overlapRatio * 70.0
        val durationAccuracy = (1.0 - abs(1.0 - minOf(durationRatio, 1.25))).coerceIn(0.0, 1.0)
        val durationPoints = durationAccuracy * 30.0

        val bedtimeExcess = (abs(bedtimeDevMin) - GRACE_MINUTES).coerceAtLeast(0)
        val wakeExcess = (abs(wakeDevMin) - GRACE_MINUTES).coerceAtLeast(0)
        val timingPenalty = ((bedtimeExcess + wakeExcess) / 15.0) * PENALTY_PER_EXCESS_15_MIN

        val finalScore = (overlapPoints + durationPoints - timingPenalty).roundToInt().coerceIn(0, 100)

        return Result(
            score = finalScore,
            overlapRatio = overlapRatio,
            durationRatio = durationRatio,
            bedtimeDeviationMinutes = bedtimeDevMin,
            wakeDeviationMinutes = wakeDevMin,
            actualDurationMinutes = actualDurationMin,
            targetDurationMinutes = targetDurationMin,
        )
    }

    private fun resolveWindowStartDate(
        actualStartDate: LocalDate,
        actualStartTime: LocalTime,
        target: TargetSleepWindow,
    ): LocalDate {
        if (!target.crossesMidnight) return actualStartDate
        val minuteOfDay = actualStartTime.hour * 60 + actualStartTime.minute
        // If user went to bed after midnight (e.g., 01:00 for a 23:00–07:00 window),
        // the target window started on the previous calendar day.
        return if (minuteOfDay < target.endMinuteOfDay + 180) {
            actualStartDate.minusDays(1)
        } else {
            actualStartDate
        }
    }
}
