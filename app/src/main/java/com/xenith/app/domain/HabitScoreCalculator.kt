package com.xenith.app.domain

import kotlin.math.roundToInt

/**
 * Computes a deterministic 0..100 Habit Score summarizing daily rhythm discipline.
 */
object HabitScoreCalculator {
    data class DailyInput(
        val completedRests: Int,
        val restViolations: Int = 0,
        val emergencyOverrides: Int = 0,
        val activeSessionsStarted: Int = 0,
        val sleepAdherenceScore: Int = 100,
        val tamperFlags: Int = 0,
    ) {
        init {
            require(completedRests >= 0) { "completedRests must be non-negative" }
            require(restViolations >= 0) { "restViolations must be non-negative" }
            require(emergencyOverrides >= 0) { "emergencyOverrides must be non-negative" }
            require(activeSessionsStarted >= 0) { "activeSessionsStarted must be non-negative" }
            require(sleepAdherenceScore in 0..100) { "sleepAdherenceScore must be in 0..100" }
            require(tamperFlags >= 0) { "tamperFlags must be non-negative" }
        }
    }

    data class Breakdown(
        val totalScore: Int,
        val rhythmComponent: Int,
        val sleepComponent: Int,
        val penaltyPoints: Int,
    )

    private const val RHYTHM_WEIGHT = 0.70
    private const val SLEEP_WEIGHT = 0.30
    private const val REST_VIOLATION_PENALTY = 10
    private const val OVERRIDE_PENALTY = 15
    private const val TAMPER_PENALTY = 20

    fun calculate(input: DailyInput): Breakdown {
        val totalRestsExpected = input.completedRests + input.restViolations + input.emergencyOverrides
        val rhythmBase = if (totalRestsExpected == 0) {
            // No enforced rests triggered yet today: reward clean slate based on sleep discipline.
            100.0
        } else {
            (input.completedRests.toDouble() / totalRestsExpected.toDouble()) * 100.0
        }

        val rhythmComponent = rhythmBase.roundToInt().coerceIn(0, 100)
        val sleepComponent = input.sleepAdherenceScore.coerceIn(0, 100)
        val penalty = (input.restViolations * REST_VIOLATION_PENALTY) +
            (input.emergencyOverrides * OVERRIDE_PENALTY) +
            (input.tamperFlags * TAMPER_PENALTY)

        val weighted = (rhythmComponent * RHYTHM_WEIGHT) + (sleepComponent * SLEEP_WEIGHT)
        val finalScore = (weighted - penalty).roundToInt().coerceIn(0, 100)

        return Breakdown(
            totalScore = finalScore,
            rhythmComponent = rhythmComponent,
            sleepComponent = sleepComponent,
            penaltyPoints = penalty,
        )
    }
}
