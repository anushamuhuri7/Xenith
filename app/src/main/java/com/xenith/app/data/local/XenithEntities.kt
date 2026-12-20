package com.xenith.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "app_usage_sessions",
    indices = [
        Index(value = ["dateKey"]),
        Index(value = ["packageName", "startTimeMs"]),
    ],
)
data class AppUsageSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val packageName: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val durationMs: Long,
    val dateKey: String,
    val closedByShutdown: Boolean = false,
)

@Entity(
    tableName = "daily_aggregates",
    primaryKeys = ["dateKey", "packageName"],
)
data class DailyAggregateEntity(
    val dateKey: String,
    val packageName: String,
    val totalDurationMs: Long,
    val sessionCount: Int,
    val lastUpdatedWallMs: Long,
)

@Entity(tableName = "sleep_windows")
data class SleepWindowEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val label: String,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val isEnabled: Boolean = true,
    val updatedAtWallMs: Long,
)

@Entity(
    tableName = "sleep_records",
    indices = [Index(value = ["dateKey"])],
)
data class SleepRecordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val dateKey: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val durationMinutes: Int,
    val adherenceScore: Int,
    val source: String = "manual",
)

@Entity(
    tableName = "accountability_events",
    indices = [
        Index(value = ["eventType"]),
        Index(value = ["wallTimeMs"]),
    ],
)
data class AccountabilityEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val eventType: String,
    val wallTimeMs: Long,
    val elapsedRealtimeMs: Long,
    val packageName: String? = null,
    val detail: String? = null,
)

@Entity(tableName = "selected_apps")
data class SelectedAppEntity(
    @PrimaryKey
    val packageName: String,
    val appLabel: String,
    val isTracked: Boolean = true,
    val addedAtWallMs: Long,
)

@Entity(
    tableName = "pending_sync_events",
    indices = [Index(value = ["synced", "createdAtWallMs"])],
)
data class PendingSyncEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val eventType: String,
    val payloadJson: String,
    val createdAtWallMs: Long,
    val attemptCount: Int = 0,
    val synced: Boolean = false,
)
