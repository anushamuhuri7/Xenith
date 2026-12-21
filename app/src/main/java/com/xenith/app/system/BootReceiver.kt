package com.xenith.app.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.xenith.app.AppDefaults
import com.xenith.app.data.local.AccountabilityEventEntity
import com.xenith.app.data.local.PendingSyncEventEntity
import com.xenith.app.data.local.XenithDatabase
import com.xenith.app.data.local.XenithPreferences
import com.xenith.app.domain.AccountabilityEventType
import com.xenith.app.domain.ContinuousSessionStateMachine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Restores persisted Xenith session state and logs reboot / package-replace markers on
 * `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val nowElapsed = SystemClock.elapsedRealtime()
                val nowWall = System.currentTimeMillis()
                val database = XenithDatabase.getInstance(appContext)
                val preferences = XenithPreferences(appContext)
                val runtime = preferences.loadRuntimeState()

                val markerDetail = if (action == Intent.ACTION_BOOT_COMPLETED) {
                    "boot_completed"
                } else {
                    "my_package_replaced"
                }

                val stateMachine = ContinuousSessionStateMachine(
                    initialConfig = AppDefaults.currentRhythmConfig,
                    initialSnapshot = runtime.snapshot,
                )

                if (action == Intent.ACTION_BOOT_COMPLETED) {
                    stateMachine.onDeviceRebooted(nowElapsed, nowWall)
                    val events = stateMachine.drainEvents()
                    preferences.saveSnapshot(stateMachine.snapshot)
                    preferences.saveUsageCursor(nowWall, null)

                    for (event in events) {
                        database.accountabilityEventDao().insert(
                            AccountabilityEventEntity(
                                eventType = event.type.name,
                                wallTimeMs = event.wallTimeMs,
                                elapsedRealtimeMs = event.elapsedRealtimeMs,
                                packageName = event.packageName,
                                detail = "$markerDetail:${event.detail.orEmpty()}",
                            ),
                        )
                    }
                } else {
                    database.accountabilityEventDao().insert(
                        AccountabilityEventEntity(
                            eventType = AccountabilityEventType.DEVICE_REBOOTED.name,
                            wallTimeMs = nowWall,
                            elapsedRealtimeMs = nowElapsed,
                            detail = markerDetail,
                        ),
                    )
                }

                database.pendingSyncEventDao().insert(
                    PendingSyncEventEntity(
                        eventType = AccountabilityEventType.DEVICE_REBOOTED.name,
                        payloadJson = """{"marker":"$markerDetail","wallMs":$nowWall}""",
                        createdAtWallMs = nowWall,
                    ),
                )

                if (runtime.monitoringEnabled) {
                    AppMonitorService.start(appContext)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
