package com.xenith.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xenith.app.data.local.XenithPreferences
import com.xenith.app.domain.ContinuousSessionStateMachine
import com.xenith.app.domain.RhythmConfig
import com.xenith.app.domain.SessionState
import com.xenith.app.system.AppMonitorService
import com.xenith.app.system.HealthConnectStatus
import com.xenith.app.system.MascotOverlayController
import com.xenith.app.system.PermissionHelper
import com.xenith.app.system.PermissionSnapshot
import com.xenith.app.ui.mascot.MascotState
import com.xenith.app.ui.mascot.XenithMascot
import com.xenith.app.ui.theme.XenithTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            XenithTheme {
                XenithDashboardScreen()
            }
        }
    }
}

@Composable
fun XenithDashboardScreen(
    config: RhythmConfig = AppDefaults.currentRhythmConfig,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val preferences = remember(context) { XenithPreferences(context) }
    val stateMachine = remember(config) { ContinuousSessionStateMachine(config) }
    val monitoringEnabled by preferences.monitoringEnabledFlow.collectAsStateWithLifecycle(initialValue = false)

    var permissions by remember { mutableStateOf(PermissionHelper.snapshot(context)) }
    var previewMascotState by remember { mutableStateOf(MascotState.REST_IDLE) }
    var showOverlayHint by remember { mutableStateOf(false) }

    val previewOverlayController = remember(context) {
        MascotOverlayController(context)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissions = PermissionHelper.snapshot(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            previewOverlayController.dismiss()
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        permissions = PermissionHelper.snapshot(context)
    }

    val requestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            PermissionHelper.openNotificationSettings(context)
        }
    }

    val launchOverlayPreview: () -> Unit = {
        if (PermissionHelper.hasOverlayPermission(context)) {
            showOverlayHint = false
            previewOverlayController.show(
                initialState = previewMascotState,
                remainingMs = config.restDurationMs,
                totalDurationMs = config.restDurationMs,
                overrideHoldDurationMs = config.overrideHoldDurationMs,
            )
        } else {
            showOverlayHint = true
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            val isExpanded = maxWidth >= 600.dp

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (isExpanded) 32.dp else 20.dp, vertical = 24.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (isExpanded) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 1040.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            HeroHeader()
                            RhythmDefaultsGrid(config = config)
                            MascotPreviewCard(
                                selectedState = previewMascotState,
                                onSelectState = { previewMascotState = it },
                                onLaunchOverlayPreview = launchOverlayPreview,
                                showOverlayHint = showOverlayHint,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            PermissionsAndServiceCard(
                                permissions = permissions,
                                monitoringEnabled = monitoringEnabled,
                                onOpenUsageSettings = { PermissionHelper.openUsageAccessSettings(context) },
                                onOpenOverlaySettings = { PermissionHelper.openOverlaySettings(context) },
                                onRequestNotifications = requestNotifications,
                                onOpenBatterySettings = { PermissionHelper.openBatteryOptimizationSettings(context) },
                                onToggleService = {
                                    if (monitoringEnabled) {
                                        AppMonitorService.stop(context)
                                    } else {
                                        AppMonitorService.start(context)
                                    }
                                },
                            )
                            StateMachineCard(currentState = stateMachine.snapshot.state)
                            CoreRulesCard(config = config)
                            FoundationCard()
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        HeroHeader()
                        RhythmDefaultsGrid(config = config)
                        PermissionsAndServiceCard(
                            permissions = permissions,
                            monitoringEnabled = monitoringEnabled,
                            onOpenUsageSettings = { PermissionHelper.openUsageAccessSettings(context) },
                            onOpenOverlaySettings = { PermissionHelper.openOverlaySettings(context) },
                            onRequestNotifications = requestNotifications,
                            onOpenBatterySettings = { PermissionHelper.openBatteryOptimizationSettings(context) },
                            onToggleService = {
                                if (monitoringEnabled) {
                                    AppMonitorService.stop(context)
                                } else {
                                    AppMonitorService.start(context)
                                }
                            },
                        )
                        MascotPreviewCard(
                            selectedState = previewMascotState,
                            onSelectState = { previewMascotState = it },
                            onLaunchOverlayPreview = launchOverlayPreview,
                            showOverlayHint = showOverlayHint,
                        )
                        StateMachineCard(currentState = stateMachine.snapshot.state)
                        CoreRulesCard(config = config)
                        FoundationCard()
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroHeader() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        XenithMascot(
            state = MascotState.REST_IDLE,
            modifier = Modifier.size(68.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.app_tagline).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.home_headline),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Text(
        text = stringResource(R.string.home_subheadline),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PermissionsAndServiceCard(
    permissions: PermissionSnapshot,
    monitoringEnabled: Boolean,
    onOpenUsageSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onToggleService: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.section_permissions),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(
                        if (monitoringEnabled) R.string.monitoring_status_on else R.string.monitoring_status_off,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (monitoringEnabled) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            PermissionRow(
                title = stringResource(R.string.perm_usage_access),
                statusText = stringResource(
                    if (permissions.usageStatsGranted) R.string.perm_status_granted else R.string.perm_status_missing,
                ),
                isPositive = permissions.usageStatsGranted,
                actionLabel = stringResource(R.string.action_open_settings),
                onAction = onOpenUsageSettings,
            )
            PermissionRow(
                title = stringResource(R.string.perm_overlay),
                statusText = stringResource(
                    if (permissions.overlayGranted) R.string.perm_status_granted else R.string.perm_status_missing,
                ),
                isPositive = permissions.overlayGranted,
                actionLabel = stringResource(R.string.action_open_settings),
                onAction = onOpenOverlaySettings,
            )
            PermissionRow(
                title = stringResource(R.string.perm_notifications),
                statusText = stringResource(
                    if (permissions.notificationsGranted) R.string.perm_status_granted else R.string.perm_status_missing,
                ),
                isPositive = permissions.notificationsGranted,
                actionLabel = stringResource(R.string.action_grant_notifications),
                onAction = onRequestNotifications,
            )
            PermissionRow(
                title = stringResource(R.string.perm_battery),
                statusText = stringResource(
                    if (permissions.batteryOptimizationIgnored) R.string.perm_status_granted else R.string.perm_status_missing,
                ),
                isPositive = permissions.batteryOptimizationIgnored,
                actionLabel = stringResource(R.string.action_open_settings),
                onAction = onOpenBatterySettings,
            )
            PermissionRow(
                title = stringResource(R.string.perm_health_connect),
                statusText = stringResource(
                    if (permissions.healthConnectStatus == HealthConnectStatus.AVAILABLE) {
                        R.string.perm_status_available
                    } else {
                        R.string.perm_status_unavailable
                    },
                ),
                isPositive = permissions.healthConnectStatus == HealthConnectStatus.AVAILABLE,
                actionLabel = null,
                onAction = null,
            )

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onToggleService,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    text = stringResource(
                        if (monitoringEnabled) R.string.action_stop_monitoring else R.string.action_start_monitoring,
                    ),
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    statusText: String,
    isPositive: Boolean,
    actionLabel: String?,
    onAction: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = if (isPositive) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(text = actionLabel)
            }
        }
    }
}

@Composable
private fun MascotPreviewCard(
    selectedState: MascotState,
    onSelectState: (MascotState) -> Unit,
    onLaunchOverlayPreview: () -> Unit,
    showOverlayHint: Boolean,
) {
    val stateLabels = listOf(
        MascotState.REST_ENTER to stringResource(R.string.mascot_state_rest_enter),
        MascotState.REST_IDLE to stringResource(R.string.mascot_state_rest_idle),
        MascotState.OVERRIDE_HOLD to stringResource(R.string.mascot_state_override_hold),
        MascotState.OVERRIDE_USED to stringResource(R.string.mascot_state_override_used),
        MascotState.SLEEP to stringResource(R.string.mascot_state_sleep),
        MascotState.COMPLETE to stringResource(R.string.mascot_state_complete),
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.section_mascot_preview),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth(),
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF0E0F18)),
                contentAlignment = Alignment.Center,
            ) {
                XenithMascot(
                    state = selectedState,
                    modifier = Modifier.size(144.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                stateLabels.forEach { (state, label) ->
                    FilterChip(
                        selected = selectedState == state,
                        onClick = { onSelectState(state) },
                        label = { Text(text = label) },
                    )
                }
            }

            OutlinedButton(
                onClick = onLaunchOverlayPreview,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(text = stringResource(R.string.action_launch_overlay_preview))
            }

            if (showOverlayHint) {
                Text(
                    text = stringResource(R.string.overlay_permission_required_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun RhythmDefaultsGrid(config: RhythmConfig) {
    val activeMinutes = config.activeLimitMs / 60_000L
    val restMinutes = config.restDurationMs / 60_000L
    val graceSeconds = config.gracePeriodMs / 1_000L

    val sleepStart = stringResource(
        R.string.time_format_hhmm,
        AppDefaults.DEFAULT_SLEEP_START_MINUTE_OF_DAY / 60,
        AppDefaults.DEFAULT_SLEEP_START_MINUTE_OF_DAY % 60,
    )
    val sleepEnd = stringResource(
        R.string.time_format_hhmm,
        AppDefaults.DEFAULT_SLEEP_END_MINUTE_OF_DAY / 60,
        AppDefaults.DEFAULT_SLEEP_END_MINUTE_OF_DAY % 60,
    )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.section_rhythm_defaults),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MetricTile(
                label = stringResource(R.string.metric_active_label),
                value = stringResource(R.string.metric_active_value, activeMinutes),
                accent = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                label = stringResource(R.string.metric_rest_label),
                value = stringResource(R.string.metric_rest_value, restMinutes),
                accent = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MetricTile(
                label = stringResource(R.string.metric_grace_label),
                value = stringResource(R.string.metric_grace_value, graceSeconds),
                accent = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                label = stringResource(R.string.metric_sleep_label),
                value = stringResource(R.string.metric_sleep_value, sleepStart, sleepEnd),
                accent = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun StateMachineCard(currentState: SessionState) {
    val states = listOf(
        SessionState.IDLE to stringResource(R.string.state_idle),
        SessionState.TRACKING_ACTIVE to stringResource(R.string.state_tracking_active),
        SessionState.REST_ENFORCED to stringResource(R.string.state_rest_enforced),
        SessionState.SLEEP_WINDOW_LOCKED to stringResource(R.string.state_sleep_window_locked),
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.section_domain_state),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            states.forEach { (state, label) ->
                val isActive = state == currentState
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            },
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (isActive) {
                        Text(
                            text = stringResource(R.string.state_current_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoreRulesCard(config: RhythmConfig) {
    val graceSeconds = config.gracePeriodMs / 1_000L
    val rules = listOf(
        stringResource(R.string.rule_switch_apps),
        stringResource(R.string.rule_grace_window, graceSeconds),
        stringResource(R.string.rule_override),
        stringResource(R.string.rule_sleep_split),
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.section_rules),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            rules.forEach { rule ->
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 7.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Text(
                        text = rule,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun FoundationCard() {
    val items = listOf(
        stringResource(R.string.readiness_domain),
        stringResource(R.string.readiness_edge_to_edge),
        stringResource(R.string.readiness_adaptive),
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.section_readiness),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            items.forEach { item ->
                Text(
                    text = item,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (BuildConfig.DEBUG) {
                Text(
                    text = stringResource(R.string.readiness_debug_overrides),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 915)
@Composable
private fun XenithPhonePreview() {
    XenithTheme(darkTheme = true) {
        XenithDashboardScreen()
    }
}
