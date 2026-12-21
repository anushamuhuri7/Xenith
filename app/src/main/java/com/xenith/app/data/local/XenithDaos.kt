package com.xenith.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AppUsageSessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: AppUsageSessionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<AppUsageSessionEntity>)

    @Query("SELECT * FROM app_usage_sessions WHERE dateKey = :dateKey ORDER BY startTimeMs DESC")
    fun observeByDate(dateKey: String): Flow<List<AppUsageSessionEntity>>

    @Query("SELECT * FROM app_usage_sessions WHERE dateKey = :dateKey ORDER BY startTimeMs ASC")
    suspend fun getByDate(dateKey: String): List<AppUsageSessionEntity>

    @Query("SELECT DISTINCT dateKey FROM app_usage_sessions ORDER BY dateKey DESC LIMIT 365")
    suspend fun getRecentDateKeys(): List<String>

    @Query("DELETE FROM app_usage_sessions WHERE endTimeMs < :cutoffWallMs")
    suspend fun deleteOlderThan(cutoffWallMs: Long): Int
}

@Dao
interface DailyAggregateDao {
    @Upsert
    suspend fun upsert(aggregate: DailyAggregateEntity)

    @Query(
        "SELECT * FROM daily_aggregates WHERE dateKey = :dateKey AND packageName = :packageName LIMIT 1",
    )
    suspend fun getForDayAndPackage(dateKey: String, packageName: String): DailyAggregateEntity?

    @Query("SELECT * FROM daily_aggregates WHERE dateKey = :dateKey ORDER BY totalDurationMs DESC")
    fun observeByDate(dateKey: String): Flow<List<DailyAggregateEntity>>

    @Transaction
    suspend fun addUsage(
        dateKey: String,
        packageName: String,
        additionalDurationMs: Long,
        additionalSessions: Int,
        updatedAtWallMs: Long,
    ) {
        val existing = getForDayAndPackage(dateKey, packageName)
        val merged = DailyAggregateEntity(
            dateKey = dateKey,
            packageName = packageName,
            totalDurationMs = (existing?.totalDurationMs ?: 0L) + additionalDurationMs.coerceAtLeast(0L),
            sessionCount = (existing?.sessionCount ?: 0) + additionalSessions.coerceAtLeast(0),
            lastUpdatedWallMs = updatedAtWallMs,
        )
        upsert(merged)
    }
}

@Dao
interface SleepWindowDao {
    @Upsert
    suspend fun upsert(window: SleepWindowEntity): Long

    @Query("SELECT * FROM sleep_windows WHERE isEnabled = 1 ORDER BY id ASC")
    fun observeEnabled(): Flow<List<SleepWindowEntity>>

    @Query("SELECT * FROM sleep_windows WHERE isEnabled = 1 ORDER BY id ASC")
    suspend fun getEnabled(): List<SleepWindowEntity>

    @Query("DELETE FROM sleep_windows WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface SleepRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: SleepRecordEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<SleepRecordEntity>)

    @Query("SELECT * FROM sleep_records WHERE dateKey = :dateKey ORDER BY startTimeMs DESC")
    fun observeByDate(dateKey: String): Flow<List<SleepRecordEntity>>

    @Query("SELECT * FROM sleep_records ORDER BY endTimeMs DESC LIMIT 1")
    suspend fun getLatest(): SleepRecordEntity?
}

@Dao
interface AccountabilityEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: AccountabilityEventEntity): Long

    @Query("SELECT * FROM accountability_events ORDER BY wallTimeMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<AccountabilityEventEntity>>

    @Query(
        "SELECT COUNT(*) FROM accountability_events " +
            "WHERE eventType = :eventType AND wallTimeMs >= :sinceWallMs",
    )
    suspend fun countSince(eventType: String, sinceWallMs: Long): Int

    @Query("DELETE FROM accountability_events WHERE wallTimeMs >= :sinceWallMs AND (eventType LIKE 'DEMO_%' OR detail LIKE 'debug_test%')")
    suspend fun clearDebugEventsSince(sinceWallMs: Long): Int
}

@Dao
interface SelectedAppDao {
    @Upsert
    suspend fun upsert(app: SelectedAppEntity)

    @Upsert
    suspend fun upsertAll(apps: List<SelectedAppEntity>)

    @Query("SELECT * FROM selected_apps WHERE isTracked = 1 ORDER BY appLabel ASC")
    fun observeTracked(): Flow<List<SelectedAppEntity>>

    @Query("SELECT packageName FROM selected_apps WHERE isTracked = 1")
    suspend fun getTrackedPackageNames(): List<String>

    @Query("DELETE FROM selected_apps WHERE packageName = :packageName")
    suspend fun remove(packageName: String)
}

@Dao
interface PendingSyncEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: PendingSyncEventEntity): Long

    @Query(
        "SELECT * FROM pending_sync_events " +
            "WHERE synced = 0 ORDER BY createdAtWallMs ASC LIMIT :limit",
    )
    suspend fun getUnsynced(limit: Int = 50): List<PendingSyncEventEntity>

    @Query("UPDATE pending_sync_events SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query("UPDATE pending_sync_events SET attemptCount = attemptCount + 1 WHERE id = :id")
    suspend fun incrementAttempts(id: Long)

    @Query("SELECT COUNT(*) FROM pending_sync_events WHERE synced = 0")
    fun observeUnsyncedCount(): Flow<Int>
}
