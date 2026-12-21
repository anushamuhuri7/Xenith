package com.xenith.app.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.xenith.app.AppDefaults
import com.xenith.app.MainActivity
import com.xenith.app.R
import com.xenith.app.data.local.AccountabilityEventEntity
import com.xenith.app.data.local.PendingSyncEventEntity
import com.xenith.app.data.local.XenithDatabase
import com.xenith.app.data.local.XenithPreferences
import com.xenith.app.domain.AccountabilityEventType
import com.xenith.app.domain.ContinuousSessionStateMachine
import com.xenith.app.domain.DomainEvent
import com.xenith.app.domain.SessionState
import com.xenith.app.domain.RhythmConfig
import com.xenith.app.domain.SleepAdherenceCalculator
import com.xenith.app.domain.TamperDetector
import com.xenith.app.ui.mascot.MascotFormatter
import com.xenith.app.ui.mascot.MascotState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

/**
 * Foreground monitoring service driving Xenith's continuous session state machine with
 * explicit monotonic timestamp deltas (never `scheduleAtFixedRate()` catch-up bursts).
 */
class AppMonitorService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var monitorJob: Job? = null

    private lateinit var database: XenithDatabase
    private lateinit var preferences: XenithPreferences
    private lateinit var usageEventTracker: UsageEventTracker
    private lateinit var stateMachine: ContinuousSessionStateMachine
    private lateinit var overlayController: MascotOverlayController

    private var lastTickElapsedMs: Long = 0L
    private var lastTickWallMs: Long = 0L
    private var lastUsagePollElapsedMs: Long = 0L
    private var lastNotifiedStatus: String = ""
    @Volatile private var pendingTriggerRest = false
    @Volatile private var pendingConfig: RhythmConfig? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val elapsed = SystemClock.elapsedRealtime()
            val wall = System.currentTimeMillis()
            serviceScope.launch {
                if (!::stateMachine.isInitialized) return@launch
                when (action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        stateMachine.onScreenOff(elapsed, wall)
                        persistStateAndEvents(stateMachine.drainEvents())
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        stateMachine.onScreenOn(elapsed, wall)
                        persistStateAndEvents(stateMachine.drainEvents())
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        database = XenithDatabase.getInstance(this)
        preferences = XenithPreferences(this)
        usageEventTracker = UsageEventTracker(this, database, preferences)
        overlayController = MascotOverlayController(
            context = this,
            onEmergencyOverrideConfirmed = {
                serviceScope.launch {
                    val elapsed = SystemClock.elapsedRealtime()
                    val wall = System.currentTimeMillis()
                    if (::stateMachine.isInitialized && stateMachine.onEmergencyOverride(elapsed, wall)) {
                        persistStateAndEvents(stateMachine.drainEvents())
                        updateNotification(elapsed)
                    }
                }
            },
        )

        ensureNotificationChannel()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(screenReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            serviceScope.launch {
                preferences.setMonitoringEnabled(false)
                overlayController.dismiss()
                stopSelf()
            }
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_TRIGGER_REST && ::stateMachine.isInitialized) {
            serviceScope.launch {
                val elapsed = SystemClock.elapsedRealtime()
                val wall = System.currentTimeMillis()
                stateMachine.triggerRestNow(elapsed, wall)
                val events = stateMachine.drainEvents()
                handleOverlaySync(events, elapsed)
                persistStateAndEvents(events)
                updateNotification(elapsed)
            }
            return START_STICKY
        }
        if (intent?.action == ACTION_TRIGGER_REST) {
            pendingTriggerRest = true
            if (monitorJob?.isActive == true) return START_STICKY
        }

        startForegroundCompat(buildNotification(getString(R.string.notification_status_starting)))

        if (monitorJob?.isActive != true) {
            monitorJob = serviceScope.launch {
                preferences.setMonitoringEnabled(true)
                val runtime = preferences.loadRuntimeState()
                val storedConfig = preferences.rhythmConfigFlow.first()
                AppDefaults.hydratePersistedConfig(storedConfig.takeUnless { it.isProductionDefault })
                stateMachine = ContinuousSessionStateMachine(
                    initialConfig = AppDefaults.currentRhythmConfig,
                    initialSnapshot = runtime.snapshot,
                )
                if (intent?.action == ACTION_TRIGGER_REST || pendingTriggerRest) {
                    pendingTriggerRest = false
                    stateMachine.triggerRestNow(SystemClock.elapsedRealtime(), System.currentTimeMillis())
                    val events = stateMachine.drainEvents()
                    handleOverlaySync(events, SystemClock.elapsedRealtime())
                    persistStateAndEvents(events)
                }

                lastTickElapsedMs = SystemClock.elapsedRealtime()
                lastTickWallMs = System.currentTimeMillis()
                lastUsagePollElapsedMs = 0L

                serviceScope.launch {
                    preferences.rhythmConfigFlow.collect { nextConfig ->
                        AppDefaults.hydratePersistedConfig(nextConfig.takeUnless { it.isProductionDefault })
                        pendingConfig = nextConfig
                    }
                }

                runMonitorLoop()
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        runCatching { unregisterReceiver(screenReceiver) }
        overlayController.dismiss()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun runMonitorLoop() {
        while (serviceScope.isActive) {
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowWall = System.currentTimeMillis()
            pendingConfig?.let { nextConfig ->
                pendingConfig = null
                stateMachine.updateConfig(nextConfig, nowElapsed, nowWall)
            }
            val elapsedDelta = (nowElapsed - lastTickElapsedMs).coerceAtLeast(0L)

            // Guard against wall-clock tampering or unexpected monotonic resets.
            val tamperSignals = TamperDetector.inspect(
                previousWallMs = lastTickWallMs,
                previousElapsedMs = lastTickElapsedMs,
                currentWallMs = nowWall,
                currentElapsedMs = nowElapsed,
            )
            if (tamperSignals.isNotEmpty()) {
                for (signal in tamperSignals) {
                    logAccountabilityEvent(
                        DomainEvent(
                            type = AccountabilityEventType.TAMPER_DETECTED,
                            wallTimeMs = nowWall,
                            elapsedRealtimeMs = nowElapsed,
                            detail = "${signal.type.name}:drift_ms=${signal.driftMs}",
                        ),
                    )
                }
            }

            // Poll UsageStatsManager periodically (not on every 1s UI tick) for battery efficiency.
            val shouldPollUsage = lastUsagePollElapsedMs == 0L ||
                (nowElapsed - lastUsagePollElapsedMs) >= USAGE_POLL_INTERVAL_MS
            if (shouldPollUsage) {
                lastUsagePollElapsedMs = nowElapsed
                val poll = usageEventTracker.pollAndPersist(nowWall, nowElapsed)
                val trackedPackages = database.selectedAppDao().getTrackedPackageNames().toSet()

                if (poll.shutdownDetected) {
                    stateMachine.onDeviceRebooted(nowElapsed, nowWall)
                }

                val activePkg = poll.activePackage
                if (activePkg != null && activePkg in trackedPackages) {
                    stateMachine.onDistractingAppEntered(activePkg, nowElapsed, nowWall)
                } else if (stateMachine.snapshot.state == SessionState.TRACKING_ACTIVE &&
                    !stateMachine.snapshot.isPaused
                ) {
                    stateMachine.onDistractingAppExited(null, nowElapsed, nowWall)
                }
            }

            // Evaluate active sleep window from Room (falling back to AppDefaults if none configured).
            val schedule = preferences.loadSleepSchedule()
            val sleepWindows = database.sleepWindowDao().getEnabled()
            val inSleepWindow = if (sleepWindows.isNotEmpty()) {
                sleepWindows.any { win ->
                    SleepAdherenceCalculator.isInsideWindow(
                        wallTimeMs = nowWall,
                        window = SleepAdherenceCalculator.TargetSleepWindow(
                            startMinuteOfDay = win.startMinuteOfDay,
                            endMinuteOfDay = win.endMinuteOfDay,
                        ),
                    )
                }
            } else {
                SleepAdherenceCalculator.isInsideWindow(
                    wallTimeMs = nowWall,
                    window = SleepAdherenceCalculator.TargetSleepWindow(
                        startMinuteOfDay = schedule.first,
                        endMinuteOfDay = schedule.second,
                    ),
                )
            }
            stateMachine.onSleepWindowChanged(inSleepWindow, nowElapsed, nowWall)

            // Advance monotonic timer using explicit current elapsedRealtime.
            if (elapsedDelta >= 0L) {
                stateMachine.onTick(nowElapsed, nowWall)
            }

            val events = stateMachine.drainEvents()
            handleOverlaySync(events, nowElapsed)
            persistStateAndEvents(events)
            updateNotification(nowElapsed)

            lastTickElapsedMs = nowElapsed
            lastTickWallMs = nowWall

            delay(TICK_INTERVAL_MS)
        }
    }

    private fun handleOverlaySync(events: List<DomainEvent>, nowElapsed: Long) {
        val snapshot = stateMachine.snapshot
        val restTotalMs = AppDefaults.restDurationMs

        if (events.any { it.type == AccountabilityEventType.REST_ENFORCED_STARTED }) {
            if (!PermissionHelper.hasOverlayPermission(this)) return
            overlayController.show(
                initialState = MascotState.REST_ENTER,
                remainingMs = snapshot.remainingRestMs(nowElapsed),
                totalDurationMs = restTotalMs,
                overrideHoldDurationMs = AppDefaults.overrideHoldDurationMs,
            )
            return
        }

        if (events.any { it.type == AccountabilityEventType.SLEEP_LOCK_ENTERED }) {
            if (!PermissionHelper.hasOverlayPermission(this)) return
            overlayController.show(
                initialState = MascotState.SLEEP,
                remainingMs = 0L,
                totalDurationMs = 1L,
                overrideHoldDurationMs = AppDefaults.overrideHoldDurationMs,
            )
            return
        }

        if (events.any { it.type == AccountabilityEventType.REST_COMPLETED }) {
            if (overlayController.isShowing) {
                overlayController.updateTimer(0L, restTotalMs)
                overlayController.updateState(MascotState.COMPLETE)
            }
            return
        }

        if (events.any { it.type == AccountabilityEventType.SLEEP_LOCK_EXITED }) {
            overlayController.dismiss()
            return
        }

        if (overlayController.isShowing && snapshot.state == SessionState.REST_ENFORCED) {
            overlayController.updateTimer(snapshot.remainingRestMs(nowElapsed), restTotalMs)
        }
    }

    private suspend fun persistStateAndEvents(events: List<DomainEvent>) {
        preferences.saveSnapshot(stateMachine.snapshot)
        for (event in events) {
            logAccountabilityEvent(event)
        }
    }

    private suspend fun logAccountabilityEvent(event: DomainEvent) {
        database.accountabilityEventDao().insert(
            AccountabilityEventEntity(
                eventType = event.type.name,
                wallTimeMs = event.wallTimeMs,
                elapsedRealtimeMs = event.elapsedRealtimeMs,
                packageName = event.packageName,
                detail = event.detail,
            ),
        )
        // Queue high-signal accountability events for future cloud sync.
        if (event.type == AccountabilityEventType.EMERGENCY_OVERRIDE_USED ||
            event.type == AccountabilityEventType.REST_COMPLETED ||
            event.type == AccountabilityEventType.TAMPER_DETECTED ||
            event.type == AccountabilityEventType.DEVICE_REBOOTED
        ) {
            val payload = """{"type":"${event.type.name}","wallMs":${event.wallTimeMs},"detail":"${event.detail.orEmpty().replace("\"", "'")}"}"""
            database.pendingSyncEventDao().insert(
                PendingSyncEventEntity(
                    eventType = event.type.name,
                    payloadJson = payload,
                    createdAtWallMs = event.wallTimeMs,
                ),
            )
        }
    }

    private fun updateNotification(nowElapsed: Long) {
        val snapshot = stateMachine.snapshot
        val statusText = when (snapshot.state) {
            SessionState.IDLE -> getString(R.string.state_idle)
            SessionState.TRACKING_ACTIVE -> {
                val remaining = MascotFormatter.formatCountdown(
                    snapshot.remainingActiveMs(nowElapsed, AppDefaults.currentRhythmConfig),
                )
                getString(R.string.notification_status_tracking, remaining)
            }
            SessionState.REST_ENFORCED -> {
                val remaining = MascotFormatter.formatCountdown(snapshot.remainingRestMs(nowElapsed))
                getString(R.string.notification_status_rest, remaining)
            }
            SessionState.SLEEP_WINDOW_LOCKED -> getString(R.string.state_sleep_window_locked)
        }

        if (statusText == lastNotifiedStatus) return
        lastNotifiedStatus = statusText
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AppMonitorService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_xenith)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent)
            .addAction(0, getString(R.string.notification_action_stop), stopIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "xenith_monitor_channel"
        private const val NOTIFICATION_ID = 4523
        private const val TICK_INTERVAL_MS = 1_000L
        private const val USAGE_POLL_INTERVAL_MS = 4_000L

        const val ACTION_START = "com.xenith.app.action.START_MONITOR"
        const val ACTION_STOP = "com.xenith.app.action.STOP_MONITOR"
        const val ACTION_TRIGGER_REST = "com.xenith.app.action.TRIGGER_REST"

        fun start(context: Context): Boolean {
            val intent = Intent(context, AppMonitorService::class.java).setAction(ACTION_START)
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            } catch (_: IllegalStateException) {
                // Covers ForegroundServiceStartNotAllowedException on API 31+
                false
            } catch (_: SecurityException) {
                false
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AppMonitorService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }

        fun triggerRestNow(context: Context): Boolean = try {
            val intent = Intent(context, AppMonitorService::class.java).setAction(ACTION_TRIGGER_REST)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
            true
        } catch (_: RuntimeException) { false }
    }
}
