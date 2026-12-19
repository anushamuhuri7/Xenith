package com.xenith.app

import com.xenith.app.domain.RhythmConfig

/**
 * Central defaults for Xenith's 45/23 Rhythm.
 * Production builds always enforce canonical defaults (45m active / 23m rest / 90s grace).
 * Debug builds can override durations at runtime to accelerate manual QA.
 */
object AppDefaults {
    const val DEFAULT_ACTIVE_MINUTES: Long = RhythmConfig.DEFAULT_ACTIVE_LIMIT_MINUTES
    const val DEFAULT_REST_MINUTES: Long = RhythmConfig.DEFAULT_REST_DURATION_MINUTES
    const val DEFAULT_GRACE_SECONDS: Long = RhythmConfig.DEFAULT_GRACE_PERIOD_SECONDS
    const val DEFAULT_OVERRIDE_HOLD_SECONDS: Long = RhythmConfig.DEFAULT_OVERRIDE_HOLD_SECONDS

    const val DEFAULT_SLEEP_START_MINUTE_OF_DAY: Int = 23 * 60 // 23:00
    const val DEFAULT_SLEEP_END_MINUTE_OF_DAY: Int = 7 * 60 // 07:00

    private val canonicalConfig = RhythmConfig(
        activeLimitMs = DEFAULT_ACTIVE_MINUTES * 60_000L,
        restDurationMs = DEFAULT_REST_MINUTES * 60_000L,
        gracePeriodMs = DEFAULT_GRACE_SECONDS * 1_000L,
        overrideHoldDurationMs = DEFAULT_OVERRIDE_HOLD_SECONDS * 1_000L,
    )

    @Volatile
    private var debugOverride: RhythmConfig? = null

    val currentRhythmConfig: RhythmConfig
        get() = if (BuildConfig.DEBUG) {
            debugOverride ?: canonicalConfig
        } else {
            canonicalConfig
        }

    val activeLimitMs: Long get() = currentRhythmConfig.activeLimitMs
    val restDurationMs: Long get() = currentRhythmConfig.restDurationMs
    val gracePeriodMs: Long get() = currentRhythmConfig.gracePeriodMs
    val overrideHoldDurationMs: Long get() = currentRhythmConfig.overrideHoldDurationMs

    /**
     * Applies temporary rhythm overrides in debug builds only.
     * No-op in release builds.
     */
    fun overrideForDebug(
        activeLimitMs: Long = canonicalConfig.activeLimitMs,
        restDurationMs: Long = canonicalConfig.restDurationMs,
        gracePeriodMs: Long = canonicalConfig.gracePeriodMs,
        overrideHoldDurationMs: Long = canonicalConfig.overrideHoldDurationMs,
    ) {
        if (!BuildConfig.DEBUG) return
        debugOverride = RhythmConfig(
            activeLimitMs = activeLimitMs,
            restDurationMs = restDurationMs,
            gracePeriodMs = gracePeriodMs,
            overrideHoldDurationMs = overrideHoldDurationMs,
        )
    }

    /**
     * Clears any debug override and restores canonical 45m / 23m / 90s values.
     */
    fun resetToDefaults() {
        debugOverride = null
    }
}
