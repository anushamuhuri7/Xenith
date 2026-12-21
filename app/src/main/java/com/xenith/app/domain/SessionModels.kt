package com.xenith.app.domain

/**
 * Pure Kotlin domain configuration for the 45/23 Rhythm state machine and calculators.
 * Zero Android framework dependencies.
 */
data class RhythmConfig(
    val activeLimitMs: Long = DEFAULT_ACTIVE_LIMIT_MS,
    val restDurationMs: Long = DEFAULT_REST_DURATION_MS,
    val gracePeriodMs: Long = DEFAULT_GRACE_PERIOD_MS,
    val overrideHoldDurationMs: Long = DEFAULT_OVERRIDE_HOLD_MS,
) {
    init {
        require(activeLimitMs > 0L) { "activeLimitMs must be positive" }
        require(restDurationMs > 0L) { "restDurationMs must be positive" }
        require(gracePeriodMs >= 0L) { "gracePeriodMs must be non-negative" }
        require(overrideHoldDurationMs > 0L) { "overrideHoldDurationMs must be positive" }
    }

    val isProductionDefault: Boolean
        get() = activeLimitMs == DEFAULT_ACTIVE_LIMIT_MS &&
            restDurationMs == DEFAULT_REST_DURATION_MS &&
            gracePeriodMs == DEFAULT_GRACE_PERIOD_MS &&
            overrideHoldDurationMs == DEFAULT_OVERRIDE_HOLD_MS

    companion object {
        const val DEFAULT_ACTIVE_LIMIT_MINUTES: Long = 45L
        const val DEFAULT_REST_DURATION_MINUTES: Long = 23L
        const val DEFAULT_GRACE_PERIOD_SECONDS: Long = 90L
        const val DEFAULT_OVERRIDE_HOLD_SECONDS: Long = 5L

        const val DEFAULT_ACTIVE_LIMIT_MS: Long = DEFAULT_ACTIVE_LIMIT_MINUTES * 60_000L
        const val DEFAULT_REST_DURATION_MS: Long = DEFAULT_REST_DURATION_MINUTES * 60_000L
        const val DEFAULT_GRACE_PERIOD_MS: Long = DEFAULT_GRACE_PERIOD_SECONDS * 1_000L
        const val DEFAULT_OVERRIDE_HOLD_MS: Long = DEFAULT_OVERRIDE_HOLD_SECONDS * 1_000L

        const val FAST_TEST_ACTIVE_MS: Long = 15_000L
        const val FAST_TEST_REST_MS: Long = 30_000L
        const val FAST_TEST_GRACE_MS: Long = 5_000L

        val PRODUCTION = RhythmConfig()
        val FAST_TEST = RhythmConfig(
            activeLimitMs = FAST_TEST_ACTIVE_MS,
            restDurationMs = FAST_TEST_REST_MS,
            gracePeriodMs = FAST_TEST_GRACE_MS,
            overrideHoldDurationMs = DEFAULT_OVERRIDE_HOLD_MS,
        )
    }
}

enum class SessionState {
    IDLE,
    TRACKING_ACTIVE,
    REST_ENFORCED,
    SLEEP_WINDOW_LOCKED,
}

enum class AccountabilityEventType {
    SESSION_STARTED,
    SESSION_PAUSED,
    SESSION_RESUMED,
    SESSION_RESET,
    REST_ENFORCED_STARTED,
    REST_COMPLETED,
    EMERGENCY_OVERRIDE_USED,
    SLEEP_LOCK_ENTERED,
    SLEEP_LOCK_EXITED,
    TAMPER_DETECTED,
    DEVICE_REBOOTED,
}

data class DomainEvent(
    val type: AccountabilityEventType,
    val wallTimeMs: Long,
    val elapsedRealtimeMs: Long,
    val packageName: String? = null,
    val detail: String? = null,
)

data class SessionSnapshot(
    val state: SessionState = SessionState.IDLE,
    val activePackage: String? = null,
    val activeAccumulatedMs: Long = 0L,
    val activeSegmentStartElapsedMs: Long? = null,
    val activeSegmentStartWallMs: Long? = null,
    val pauseStartElapsedMs: Long? = null,
    val pauseStartWallMs: Long? = null,
    val restStartElapsedMs: Long? = null,
    val restStartWallMs: Long? = null,
    val restEndsAtElapsedMs: Long? = null,
    val restEndsAtWallMs: Long? = null,
    val lastElapsedRealtimeMs: Long? = null,
    val lastWallTimeMs: Long? = null,
    val isScreenOn: Boolean = true,
    val isPaused: Boolean = false,
) {
    /**
     * Returns current accumulated active time at [nowElapsedMs], including any running segment.
     */
    fun currentActiveElapsedMs(nowElapsedMs: Long): Long {
        if (state != SessionState.TRACKING_ACTIVE || isPaused) return activeAccumulatedMs
        val segStart = activeSegmentStartElapsedMs ?: return activeAccumulatedMs
        return activeAccumulatedMs + (nowElapsedMs - segStart).coerceAtLeast(0L)
    }

    /**
     * Returns remaining active budget in milliseconds before rest is enforced.
     */
    fun remainingActiveMs(nowElapsedMs: Long, config: RhythmConfig): Long {
        return (config.activeLimitMs - currentActiveElapsedMs(nowElapsedMs)).coerceAtLeast(0L)
    }

    /**
     * Returns remaining rest duration in milliseconds while in [SessionState.REST_ENFORCED].
     */
    fun remainingRestMs(nowElapsedMs: Long): Long {
        if (state != SessionState.REST_ENFORCED) return 0L
        val endElapsed = restEndsAtElapsedMs ?: return 0L
        return (endElapsed - nowElapsedMs).coerceAtLeast(0L)
    }
}
