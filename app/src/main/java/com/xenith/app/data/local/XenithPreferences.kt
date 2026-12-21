package com.xenith.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.xenith.app.domain.SessionSnapshot
import com.xenith.app.domain.SessionState
import com.xenith.app.domain.RhythmConfig
import com.xenith.app.domain.UsageEventParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

private val Context.xenithDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "xenith_preferences",
)

data class PersistedRuntimeState(
    val snapshot: SessionSnapshot,
    val monitoringEnabled: Boolean,
    val lastUsageQueryWallMs: Long,
    val carryoverActive: UsageEventParser.ActivePackageState?,
)

class XenithPreferences(private val context: Context) {
    private object Keys {
        val MONITORING_ENABLED = booleanPreferencesKey("monitoring_enabled")
        val SESSION_STATE = stringPreferencesKey("session_state")
        val ACTIVE_PACKAGE = stringPreferencesKey("active_package")
        val ACTIVE_ACCUMULATED_MS = longPreferencesKey("active_accumulated_ms")
        val ACTIVE_SEGMENT_START_ELAPSED_MS = longPreferencesKey("active_segment_start_elapsed_ms")
        val ACTIVE_SEGMENT_START_WALL_MS = longPreferencesKey("active_segment_start_wall_ms")
        val PAUSE_START_ELAPSED_MS = longPreferencesKey("pause_start_elapsed_ms")
        val PAUSE_START_WALL_MS = longPreferencesKey("pause_start_wall_ms")
        val REST_START_ELAPSED_MS = longPreferencesKey("rest_start_elapsed_ms")
        val REST_START_WALL_MS = longPreferencesKey("rest_start_wall_ms")
        val REST_ENDS_AT_ELAPSED_MS = longPreferencesKey("rest_ends_at_elapsed_ms")
        val REST_ENDS_AT_WALL_MS = longPreferencesKey("rest_ends_at_wall_ms")
        val LAST_ELAPSED_REALTIME_MS = longPreferencesKey("last_elapsed_realtime_ms")
        val LAST_WALL_TIME_MS = longPreferencesKey("last_wall_time_ms")
        val IS_SCREEN_ON = booleanPreferencesKey("is_screen_on")
        val IS_PAUSED = booleanPreferencesKey("is_paused")
        val ACTIVE_LIMIT_MS = longPreferencesKey("rhythm_active_limit_ms")
        val REST_DURATION_MS = longPreferencesKey("rhythm_rest_duration_ms")
        val GRACE_PERIOD_MS = longPreferencesKey("rhythm_grace_period_ms")
        val OVERRIDE_HOLD_MS = longPreferencesKey("rhythm_override_hold_ms")
        val SLEEP_START_MINUTE = longPreferencesKey("sleep_start_minute")
        val SLEEP_END_MINUTE = longPreferencesKey("sleep_end_minute")

        val LAST_USAGE_QUERY_WALL_MS = longPreferencesKey("last_usage_query_wall_ms")
        val CARRYOVER_PACKAGE = stringPreferencesKey("carryover_package")
        val CARRYOVER_STARTED_AT_MS = longPreferencesKey("carryover_started_at_ms")
    }

    val monitoringEnabledFlow: Flow<Boolean> = context.xenithDataStore.data.map { prefs ->
        prefs[Keys.MONITORING_ENABLED] ?: false
    }

    val rhythmConfigFlow: Flow<RhythmConfig> = context.xenithDataStore.data.map { prefs ->
        RhythmConfig(
            activeLimitMs = prefs[Keys.ACTIVE_LIMIT_MS] ?: RhythmConfig.DEFAULT_ACTIVE_LIMIT_MS,
            restDurationMs = prefs[Keys.REST_DURATION_MS] ?: RhythmConfig.DEFAULT_REST_DURATION_MS,
            gracePeriodMs = prefs[Keys.GRACE_PERIOD_MS] ?: RhythmConfig.DEFAULT_GRACE_PERIOD_MS,
            overrideHoldDurationMs = prefs[Keys.OVERRIDE_HOLD_MS] ?: RhythmConfig.DEFAULT_OVERRIDE_HOLD_MS,
        )
    }.distinctUntilChanged()

    val sessionSnapshotFlow: Flow<SessionSnapshot> = context.xenithDataStore.data.map { prefs ->
        SessionSnapshot(
            state = prefs[Keys.SESSION_STATE]?.let { runCatching { SessionState.valueOf(it) }.getOrNull() } ?: SessionState.IDLE,
            activePackage = prefs[Keys.ACTIVE_PACKAGE],
            activeAccumulatedMs = prefs[Keys.ACTIVE_ACCUMULATED_MS] ?: 0L,
            activeSegmentStartElapsedMs = prefs[Keys.ACTIVE_SEGMENT_START_ELAPSED_MS],
            activeSegmentStartWallMs = prefs[Keys.ACTIVE_SEGMENT_START_WALL_MS],
            pauseStartElapsedMs = prefs[Keys.PAUSE_START_ELAPSED_MS],
            pauseStartWallMs = prefs[Keys.PAUSE_START_WALL_MS],
            restStartElapsedMs = prefs[Keys.REST_START_ELAPSED_MS],
            restStartWallMs = prefs[Keys.REST_START_WALL_MS],
            restEndsAtElapsedMs = prefs[Keys.REST_ENDS_AT_ELAPSED_MS],
            restEndsAtWallMs = prefs[Keys.REST_ENDS_AT_WALL_MS],
            lastElapsedRealtimeMs = prefs[Keys.LAST_ELAPSED_REALTIME_MS],
            lastWallTimeMs = prefs[Keys.LAST_WALL_TIME_MS],
            isScreenOn = prefs[Keys.IS_SCREEN_ON] ?: true,
            isPaused = prefs[Keys.IS_PAUSED] ?: false,
        )
    }.distinctUntilChanged()

    suspend fun saveRhythmConfig(config: RhythmConfig) {
        context.xenithDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_LIMIT_MS] = config.activeLimitMs
            prefs[Keys.REST_DURATION_MS] = config.restDurationMs
            prefs[Keys.GRACE_PERIOD_MS] = config.gracePeriodMs
            prefs[Keys.OVERRIDE_HOLD_MS] = config.overrideHoldDurationMs
        }
    }

    suspend fun saveSleepSchedule(startMinute: Int, endMinute: Int) {
        context.xenithDataStore.edit { prefs ->
            prefs[Keys.SLEEP_START_MINUTE] = startMinute.coerceIn(0, 1439).toLong()
            prefs[Keys.SLEEP_END_MINUTE] = endMinute.coerceIn(0, 1439).toLong()
        }
    }

    suspend fun loadSleepSchedule(): Pair<Int, Int> {
        val prefs = context.xenithDataStore.data.first()
        return (prefs[Keys.SLEEP_START_MINUTE]?.toInt() ?: 23 * 60) to
            (prefs[Keys.SLEEP_END_MINUTE]?.toInt() ?: 7 * 60)
    }

    suspend fun setMonitoringEnabled(enabled: Boolean) {
        context.xenithDataStore.edit { prefs ->
            prefs[Keys.MONITORING_ENABLED] = enabled
        }
    }

    suspend fun loadRuntimeState(): PersistedRuntimeState {
        val prefs = context.xenithDataStore.data.first()
        val stateName = prefs[Keys.SESSION_STATE]
        val state = stateName?.let {
            runCatching { SessionState.valueOf(it) }.getOrNull()
        } ?: SessionState.IDLE

        val snapshot = SessionSnapshot(
            state = state,
            activePackage = prefs[Keys.ACTIVE_PACKAGE],
            activeAccumulatedMs = prefs[Keys.ACTIVE_ACCUMULATED_MS] ?: 0L,
            activeSegmentStartElapsedMs = prefs[Keys.ACTIVE_SEGMENT_START_ELAPSED_MS],
            activeSegmentStartWallMs = prefs[Keys.ACTIVE_SEGMENT_START_WALL_MS],
            pauseStartElapsedMs = prefs[Keys.PAUSE_START_ELAPSED_MS],
            pauseStartWallMs = prefs[Keys.PAUSE_START_WALL_MS],
            restStartElapsedMs = prefs[Keys.REST_START_ELAPSED_MS],
            restStartWallMs = prefs[Keys.REST_START_WALL_MS],
            restEndsAtElapsedMs = prefs[Keys.REST_ENDS_AT_ELAPSED_MS],
            restEndsAtWallMs = prefs[Keys.REST_ENDS_AT_WALL_MS],
            lastElapsedRealtimeMs = prefs[Keys.LAST_ELAPSED_REALTIME_MS],
            lastWallTimeMs = prefs[Keys.LAST_WALL_TIME_MS],
            isScreenOn = prefs[Keys.IS_SCREEN_ON] ?: true,
            isPaused = prefs[Keys.IS_PAUSED] ?: false,
        )

        val carryoverPkg = prefs[Keys.CARRYOVER_PACKAGE]
        val carryoverStart = prefs[Keys.CARRYOVER_STARTED_AT_MS]
        val carryover = if (carryoverPkg != null && carryoverStart != null) {
            UsageEventParser.ActivePackageState(carryoverPkg, carryoverStart)
        } else {
            null
        }

        return PersistedRuntimeState(
            snapshot = snapshot,
            monitoringEnabled = prefs[Keys.MONITORING_ENABLED] ?: false,
            lastUsageQueryWallMs = prefs[Keys.LAST_USAGE_QUERY_WALL_MS] ?: 0L,
            carryoverActive = carryover,
        )
    }

    suspend fun saveSnapshot(snapshot: SessionSnapshot) {
        context.xenithDataStore.edit { prefs ->
            prefs[Keys.SESSION_STATE] = snapshot.state.name
            prefs.putOrRemove(Keys.ACTIVE_PACKAGE, snapshot.activePackage)
            prefs[Keys.ACTIVE_ACCUMULATED_MS] = snapshot.activeAccumulatedMs
            prefs.putOrRemove(Keys.ACTIVE_SEGMENT_START_ELAPSED_MS, snapshot.activeSegmentStartElapsedMs)
            prefs.putOrRemove(Keys.ACTIVE_SEGMENT_START_WALL_MS, snapshot.activeSegmentStartWallMs)
            prefs.putOrRemove(Keys.PAUSE_START_ELAPSED_MS, snapshot.pauseStartElapsedMs)
            prefs.putOrRemove(Keys.PAUSE_START_WALL_MS, snapshot.pauseStartWallMs)
            prefs.putOrRemove(Keys.REST_START_ELAPSED_MS, snapshot.restStartElapsedMs)
            prefs.putOrRemove(Keys.REST_START_WALL_MS, snapshot.restStartWallMs)
            prefs.putOrRemove(Keys.REST_ENDS_AT_ELAPSED_MS, snapshot.restEndsAtElapsedMs)
            prefs.putOrRemove(Keys.REST_ENDS_AT_WALL_MS, snapshot.restEndsAtWallMs)
            prefs.putOrRemove(Keys.LAST_ELAPSED_REALTIME_MS, snapshot.lastElapsedRealtimeMs)
            prefs.putOrRemove(Keys.LAST_WALL_TIME_MS, snapshot.lastWallTimeMs)
            prefs[Keys.IS_SCREEN_ON] = snapshot.isScreenOn
            prefs[Keys.IS_PAUSED] = snapshot.isPaused
        }
    }

    suspend fun saveUsageCursor(
        lastQueryWallMs: Long,
        carryoverActive: UsageEventParser.ActivePackageState?,
    ) {
        context.xenithDataStore.edit { prefs ->
            prefs[Keys.LAST_USAGE_QUERY_WALL_MS] = lastQueryWallMs
            prefs.putOrRemove(Keys.CARRYOVER_PACKAGE, carryoverActive?.packageName)
            prefs.putOrRemove(Keys.CARRYOVER_STARTED_AT_MS, carryoverActive?.startedAtMs)
        }
    }

    private fun <T> androidx.datastore.preferences.core.MutablePreferences.putOrRemove(
        key: Preferences.Key<T>,
        value: T?,
    ) {
        if (value == null) remove(key) else this[key] = value
    }
}
