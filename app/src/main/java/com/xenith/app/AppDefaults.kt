package com.xenith.app

import com.xenith.app.domain.RhythmConfig
import kotlinx.coroutines.flow.MutableStateFlow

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
    const val DEFAULT_SLEEP_START_MINUTE_OF_DAY: Int = 23 * 60 // 23:00
    const val DEFAULT_SLEEP_END_MINUTE_OF_DAY: Int = 7 * 60 // 07:00
    const val YOUTUBE_PACKAGE_NAME: String = "com.google.android.youtube"

    private val canonicalConfig: RhythmConfig = RhythmConfig.PRODUCTION

    private val _configFlow = MutableStateFlow(canonicalConfig)
    val currentRhythmConfig: RhythmConfig
        get() = if (BuildConfig.DEBUG) _configFlow.value else canonicalConfig

    val restDurationMs: Long get() = currentRhythmConfig.restDurationMs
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
