package com.xenith.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitScoreCalculatorTest {
    @Test
    fun perfectDayScores100() {
        val result = HabitScoreCalculator.calculate(
            HabitScoreCalculator.DailyInput(
                completedRests = 4,
                restViolations = 0,
                emergencyOverrides = 0,
                sleepAdherenceScore = 100,
                tamperFlags = 0,
            ),
        )

        assertEquals(100, result.totalScore)
        assertEquals(100, result.rhythmComponent)
        assertEquals(100, result.sleepComponent)
        assertEquals(0, result.penaltyPoints)
    }

    @Test
    fun emergencyOverridesAndViolationsReduceScore() {
        val clean = HabitScoreCalculator.calculate(
            HabitScoreCalculator.DailyInput(
                completedRests = 3,
                sleepAdherenceScore = 90,
            ),
        )
        val penalized = HabitScoreCalculator.calculate(
            HabitScoreCalculator.DailyInput(
                completedRests = 2,
                restViolations = 1,
                emergencyOverrides = 1,
                sleepAdherenceScore = 90,
            ),
        )

        assertTrue(penalized.totalScore < clean.totalScore)
        assertEquals(25, penalized.penaltyPoints)
    }

    @Test
    fun extremePenaltiesClampToZero() {
        val result = HabitScoreCalculator.calculate(
            HabitScoreCalculator.DailyInput(
                completedRests = 0,
                restViolations = 5,
                emergencyOverrides = 4,
                sleepAdherenceScore = 0,
                tamperFlags = 3,
            ),
        )

        assertEquals(0, result.totalScore)
    }

    @Test
    fun noTriggeredRestsUsesSleepScoreForWeightedCleanSlate() {
        val result = HabitScoreCalculator.calculate(
            HabitScoreCalculator.DailyInput(
                completedRests = 0,
                sleepAdherenceScore = 80,
            ),
        )

        assertEquals(100, result.rhythmComponent)
        assertEquals(80, result.sleepComponent)
        assertEquals(94, result.totalScore)
    }
}
