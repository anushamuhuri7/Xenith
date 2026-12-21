package com.xenith.app

import com.xenith.app.domain.RhythmConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single runtime configuration source for Xenith's 45/23 Rhythm.
 *
 * Production builds always enforce canonical defaults:
 * 45 minutes active / 23 minutes rest / 90 seconds grace / 5 seconds emergency override hold.
 *
 * Debug builds can override durations at runtime (and hydrate/persist overrides via DataStore)
 * to run fast tests without changing source code.
 */
object AppDefaults {
    const val DEFAULT_ACTIVE_MINUTES: Long = RhythmConfig.DEFAULT_ACTIVE_LIMIT_MINUTES
    const val DEFAULT_REST_MINUTES: Long = RhythmConfig.DEFAULT_REST_DURATION_MINUTES
    const val DEFAULT_GRACE_SECONDS: Long = RhythmConfig.DEFAULT_GRACE_PERIOD_SECONDS
    const val DEFAULT_OVERRIDE_HOLD_SECONDS: Long = RhythmConfig.DEFAULT_OVERRIDE_HOLD_SECONDS

    const val DEFAULT_SLEEP_START_MINUTE_OF_DAY: Int = 23 * 60 // 23:00
    const val DEFAULT_SLEEP_END_MINUTE_OF_DAY: Int = 7 * 60 // 07:00
    const val YOUTUBE_PACKAGE_NAME: String = "com.google.android.youtube"

    private val canonicalConfig: RhythmConfig = RhythmConfig.PRODUCTION

    private val _configFlow = MutableStateFlow(canonicalConfig)
    val configFlow: StateFlow<RhythmConfig> = _configFlow.asStateFlow()

    val currentRhythmConfig: RhythmConfig
        get() = if (BuildConfig.DEBUG) _configFlow.value else canonicalConfig

    val activeLimitMs: Long get() = currentRhythmConfig.activeLimitMs
    val restDurationMs: Long get() = currentRhythmConfig.restDurationMs
    val gracePeriodMs: Long get() = currentRhythmConfig.gracePeriodMs
    val overrideHoldDurationMs: Long get() = currentRhythmConfig.overrideHoldDurationMs
    val isTestConfigActive: Boolean get() = !currentRhythmConfig.isProductionDefault

    /**
     * Applies temporary rhythm overrides in debug builds only.
     * No-op in release builds.
     */
    fun overrideForDebug(
        activeLimitMs: Long = canonicalConfig.activeLimitMs,
        restDurationMs: Long = canonicalConfig.restDurationMs,
        gracePeriodMs: Long = canonicalConfig.gracePeriodMs,
        overrideHoldDurationMs: Long = canonicalConfig.overrideHoldDurationMs,
    ): RhythmConfig {
        if (!BuildConfig.DEBUG) return canonicalConfig
        val next = RhythmConfig(
            activeLimitMs = activeLimitMs,
            restDurationMs = restDurationMs,
            gracePeriodMs = gracePeriodMs,
            overrideHoldDurationMs = overrideHoldDurationMs,
        )
        _configFlow.value = next
        return next
    }

    /**
     * Applies a persisted [RhythmConfig] override in debug builds, or resets to canonical
     * defaults when null / in release builds.
     */
    fun hydratePersistedConfig(persisted: RhythmConfig?) {
        _configFlow.value = if (BuildConfig.DEBUG && persisted != null) {
            persisted
        } else {
            canonicalConfig
        }
    }

    /**
     * Clears any debug override and restores canonical 45m / 23m / 90s / 5s values.
     */
    fun resetToDefaults(): RhythmConfig {
        _configFlow.value = canonicalConfig
        return canonicalConfig
    }
}
