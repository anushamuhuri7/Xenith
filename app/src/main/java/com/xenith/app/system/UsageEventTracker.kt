package com.xenith.app.system

import android.app.usage.UsageEvents
import android.app.usage.UsageEventsQuery
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.UserManager
import com.xenith.app.data.local.AccountabilityEventEntity
import com.xenith.app.data.local.AppUsageSessionEntity
import com.xenith.app.data.local.XenithDatabase
import com.xenith.app.data.local.XenithPreferences
import com.xenith.app.domain.AccountabilityEventType
import com.xenith.app.domain.UsageEventParser
import java.time.Instant
import java.time.ZoneId

data class UsagePollSummary(
    val activePackage: String?,
    val ingestedSessions: Int,
    val shutdownDetected: Boolean,
)

/**
 * Wraps [UsageStatsManager.queryEvents] (using [UsageEventsQuery] on API 35+) and rolls up
 * parsed usage sessions continuously into Room while carrying active packages across windows.
 */
class UsageEventTracker(
    private val context: Context,
    private val database: XenithDatabase,
    private val preferences: XenithPreferences,
) {
    private val usageStatsManager: UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    private val userManager: UserManager? =
        context.getSystemService(Context.USER_SERVICE) as? UserManager

    suspend fun pollAndPersist(
        nowWallMs: Long,
        nowElapsedMs: Long,
        lookbackFallbackMs: Long = 10 * 60_000L,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): UsagePollSummary {
        val manager = usageStatsManager ?: return UsagePollSummary(null, 0, false)
        if (!PermissionHelper.hasUsageStatsPermission(context)) {
            return UsagePollSummary(null, 0, false)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && userManager?.isUserUnlocked == false) {
            return UsagePollSummary(null, 0, false)
        }

        val runtimeState = preferences.loadRuntimeState()
        val beginTimeMs = if (runtimeState.lastUsageQueryWallMs in 1 until nowWallMs) {
            runtimeState.lastUsageQueryWallMs
        } else {
            (nowWallMs - lookbackFallbackMs).coerceAtLeast(0L)
        }

        if (nowWallMs <= beginTimeMs) {
            return UsagePollSummary(runtimeState.carryoverActive?.packageName, 0, false)
        }

        val rawEvents = queryRawEvents(manager, beginTimeMs, nowWallMs)
        val parseResult = UsageEventParser.parse(
            events = rawEvents,
            initialActive = runtimeState.carryoverActive,
            windowEndMs = nowWallMs,
            ignoredPackages = setOf(context.packageName),
        )

        val sessionDao = database.appUsageSessionDao()
        val aggregateDao = database.dailyAggregateDao()
        val eventDao = database.accountabilityEventDao()

        for (session in parseResult.sessions) {
            // Split cross-midnight app sessions cleanly into per-day rows for accurate rollups.
            val daySegments = UsageEventParser.splitAcrossMidnight(
                startTimeMs = session.startTimeMs,
                endTimeMs = session.endTimeMs,
                zoneId = zoneId,
            )
            if (daySegments.isEmpty()) {
                val dateKey = Instant.ofEpochMilli(session.startTimeMs).atZone(zoneId).toLocalDate().toString()
                val entity = AppUsageSessionEntity(
                    packageName = session.packageName,
                    startTimeMs = session.startTimeMs,
                    endTimeMs = session.endTimeMs,
                    durationMs = session.durationMs,
                    dateKey = dateKey,
                    closedByShutdown = session.closedByShutdown,
                )
                sessionDao.insert(entity)
                aggregateDao.addUsage(
                    dateKey = dateKey,
                    packageName = session.packageName,
                    additionalDurationMs = session.durationMs,
                    additionalSessions = 1,
                    updatedAtWallMs = nowWallMs,
                )
            } else {
                daySegments.forEachIndexed { index, segment ->
                    val dateKey = segment.date.toString()
                    val isLast = index == daySegments.lastIndex
                    sessionDao.insert(
                        AppUsageSessionEntity(
                            packageName = session.packageName,
                            startTimeMs = segment.startTimeMs,
                            endTimeMs = segment.endTimeMs,
                            durationMs = segment.durationMs,
                            dateKey = dateKey,
                            closedByShutdown = session.closedByShutdown && isLast,
                        ),
                    )
                    aggregateDao.addUsage(
                        dateKey = dateKey,
                        packageName = session.packageName,
                        additionalDurationMs = segment.durationMs,
                        additionalSessions = if (index == 0) 1 else 0,
                        updatedAtWallMs = nowWallMs,
                    )
                }
            }
        }

        if (parseResult.shutdownTimestampsMs.isNotEmpty()) {
            for (shutdownTs in parseResult.shutdownTimestampsMs) {
                eventDao.insert(
                    AccountabilityEventEntity(
                        eventType = AccountabilityEventType.DEVICE_REBOOTED.name,
                        wallTimeMs = shutdownTs,
                        elapsedRealtimeMs = nowElapsedMs,
                        detail = "usage_event_device_shutdown",
                    ),
                )
            }
        }

        preferences.saveUsageCursor(
            lastQueryWallMs = nowWallMs,
            carryoverActive = parseResult.carryoverActive,
        )

        return UsagePollSummary(
            activePackage = parseResult.carryoverActive?.packageName,
            ingestedSessions = parseResult.sessions.size,
            shutdownDetected = parseResult.shutdownTimestampsMs.isNotEmpty(),
        )
    }

    private fun queryRawEvents(
        manager: UsageStatsManager,
        beginTimeMs: Long,
        endTimeMs: Long,
    ): List<UsageEventParser.RawUsageEvent> {
        val usageEvents: UsageEvents? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val query = UsageEventsQuery.Builder(beginTimeMs, endTimeMs)
                .setEventTypes(
                    UsageEventParser.EVENT_ACTIVITY_RESUMED,
                    UsageEventParser.EVENT_ACTIVITY_PAUSED,
                    UsageEventParser.EVENT_ACTIVITY_STOPPED,
                    UsageEventParser.EVENT_DEVICE_SHUTDOWN,
                )
                .build()
            manager.queryEvents(query)
        } else {
            manager.queryEvents(beginTimeMs, endTimeMs)
        }

        if (usageEvents == null) return emptyList()

        val result = mutableListOf<UsageEventParser.RawUsageEvent>()
        val event = UsageEvents.Event()
        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            val type = event.eventType
            if (
                type == UsageEventParser.EVENT_ACTIVITY_RESUMED ||
                type == UsageEventParser.EVENT_ACTIVITY_PAUSED ||
                type == UsageEventParser.EVENT_ACTIVITY_STOPPED ||
                type == UsageEventParser.EVENT_DEVICE_SHUTDOWN
            ) {
                val pkg = event.packageName ?: continue
                result.add(
                    UsageEventParser.RawUsageEvent(
                        packageName = pkg,
                        eventType = type,
                        timestampMs = event.timeStamp,
                        className = event.className,
                    ),
                )
            }
        }
        return result
    }
}
