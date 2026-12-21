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
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.xenith.app.data.local.XenithDatabase
import com.xenith.app.data.local.SelectedAppEntity
import com.xenith.app.data.local.CommunitySnapshot
import com.xenith.app.data.local.CommunityStats
import com.xenith.app.data.local.SupabaseCommunityRepository
import com.xenith.app.data.local.XenithSupabase
import com.xenith.app.data.local.XenithPreferences
import com.xenith.app.domain.ContinuousSessionStateMachine
import com.xenith.app.domain.HabitScoreCalculator
import com.xenith.app.domain.RhythmConfig
import com.xenith.app.domain.SessionState
import com.xenith.app.system.AppMonitorService
import com.xenith.app.system.HealthConnectStatus
import com.xenith.app.system.MascotOverlayController
import com.xenith.app.system.PermissionHelper
import com.xenith.app.system.PermissionSnapshot
import com.xenith.app.ui.mascot.MascotState
import com.xenith.app.ui.mascot.MascotFormatter
import com.xenith.app.ui.mascot.XenithMascot
import com.xenith.app.ui.theme.XenithTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        XenithSupabase.handleAuthDeepLink(intent)
        setContent {
            XenithTheme {
                XenithNavigation()
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        XenithSupabase.handleAuthDeepLink(intent)
    }
}

private enum class XenithTab(val title: String) { HOME("Home"), APPS("Apps"), SOCIAL("Social"), SETTINGS("Settings") }

@Composable
private fun XenithNavigation() {
    var tab by remember { mutableStateOf(XenithTab.HOME) }
    Scaffold(bottomBar = {
        NavigationBar {
            XenithTab.entries.forEach { item ->
                NavigationBarItem(selected = tab == item, onClick = { tab = item },
                    icon = { Text(item.title.take(1), fontWeight = FontWeight.Bold) },
                    label = { Text(item.title) })
            }
        }
    }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets)) {
            when (tab) {
                XenithTab.HOME -> HomeDashboardScreen()
                XenithTab.APPS -> AppsScreen()
                XenithTab.SOCIAL -> SocialScreen()
                XenithTab.SETTINGS -> SettingsScreen()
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

@Composable
private fun HomeDashboardScreen() {
    val context = LocalContext.current
    val preferences = remember(context) { XenithPreferences(context) }
    val db = remember(context) { XenithDatabase.getInstance(context) }
    val enabled by preferences.monitoringEnabledFlow.collectAsStateWithLifecycle(initialValue = false)
    val config by preferences.rhythmConfigFlow.collectAsStateWithLifecycle(initialValue = RhythmConfig.PRODUCTION)
    val snapshot by preferences.sessionSnapshotFlow.collectAsStateWithLifecycle(initialValue = com.xenith.app.domain.SessionSnapshot())
    var permissions by remember { mutableStateOf(PermissionHelper.snapshot(context)) }
    var totals by remember { mutableStateOf(Triple(0L, 0, 0)) }
    var timerTick by remember { mutableStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current
    val today = remember { java.time.LocalDate.now().toString() }
    LaunchedEffect(enabled) {
        // Android can stop a foreground service during app updates or process recreation while
        // the persisted preference remains enabled. Re-start it as soon as Xenith is opened.
        if (enabled) AppMonitorService.start(context)
    }
    LaunchedEffect(Unit) {
        while (true) {
            timerTick++
            val since = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            totals = Triple(db.appUsageSessionDao().getByDate(today).sumOf { it.durationMs },
                db.accountabilityEventDao().countSince("REST_COMPLETED", since),
                db.accountabilityEventDao().countSince("EMERGENCY_OVERRIDE_USED", since))
            kotlinx.coroutines.delay(1_000)
        }
    }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) permissions = PermissionHelper.snapshot(context) }
        lifecycle.lifecycle.addObserver(obs); onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }
    val nowElapsed = remember(timerTick) { android.os.SystemClock.elapsedRealtime() }
    val remaining = when (snapshot.state) {
        SessionState.TRACKING_ACTIVE -> snapshot.remainingActiveMs(nowElapsed, config)
        SessionState.REST_ENFORCED -> snapshot.remainingRestMs(nowElapsed)
        SessionState.SLEEP_WINDOW_LOCKED, SessionState.IDLE -> 0L
    }
    val stateLabel = when (snapshot.state) {
        SessionState.TRACKING_ACTIVE -> "Active Tracking"
        SessionState.REST_ENFORCED -> "Rest"
        SessionState.SLEEP_WINDOW_LOCKED -> "Sleep"
        SessionState.IDLE -> if (enabled) "Monitoring · waiting for a selected app" else "Idle"
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            XenithMascot(state = if (snapshot.state == SessionState.SLEEP_WINDOW_LOCKED) MascotState.SLEEP else MascotState.REST_IDLE, modifier = Modifier.size(72.dp))
            Column {
                Text("Xenith", style = MaterialTheme.typography.headlineMedium)
                Text("Your focus rhythm, at a glance", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stateLabel, style = MaterialTheme.typography.titleLarge)
                Text(if (remaining > 0) MascotFormatter.formatCountdown(remaining) else "Ready when you are", style = MaterialTheme.typography.displaySmall)
                LinearProgressIndicator(progress = {
                    val total = if (snapshot.state == SessionState.REST_ENFORCED) config.restDurationMs else config.activeLimitMs
                    if (total <= 0) 0f else (1f - remaining.toFloat() / total).coerceIn(0f, 1f)
                }, Modifier.fillMaxWidth())
                Text("${MascotFormatter.formatDurationCompact(config.activeLimitMs)} focus · ${MascotFormatter.formatDurationCompact(config.restDurationMs)} rest", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { if (enabled) AppMonitorService.stop(context) else AppMonitorService.start(context) }, Modifier.fillMaxWidth()) { Text(if (enabled) "Pause monitoring" else "Start monitoring") }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCard("Screen time today", MascotFormatter.formatDurationCompact(totals.first), Modifier.weight(1f))
            MetricCard("Breaks completed", totals.second.toString(), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCard("Habit score", "${HabitScoreCalculator.calculate(HabitScoreCalculator.DailyInput(completedRests = totals.second, emergencyOverrides = totals.third)).totalScore}", Modifier.weight(1f))
            MetricCard("Times broken", totals.third.toString(), Modifier.weight(1f))
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Permission health", style = MaterialTheme.typography.titleMedium)
                PermissionAction("Usage Access", permissions.usageStatsGranted) { PermissionHelper.openUsageAccessSettings(context) }
                PermissionAction("Display over other apps", permissions.overlayGranted) { PermissionHelper.openOverlaySettings(context) }
                PermissionAction("Notifications", permissions.notificationsGranted) { PermissionHelper.openNotificationSettings(context) }
            }
        }
        Text("Habit score builds as you complete focused sessions and rests.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable private fun MetricCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) { Column(Modifier.padding(14.dp)) { Text(title, style = MaterialTheme.typography.labelMedium); Text(value, style = MaterialTheme.typography.titleLarge) } }
}

@Composable private fun PermissionAction(label: String, good: Boolean, action: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("$label · ${if (good) "Ready" else "Needed"}")
        if (!good) TextButton(onClick = action) { Text("Fix") }
    }
}

private data class InstalledApp(val packageName: String, val label: String, val icon: android.graphics.drawable.Drawable)

@Composable
private fun AppsScreen() {
    val context = LocalContext.current
    val db = remember(context) { XenithDatabase.getInstance(context) }
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        loading = true
        apps = runCatching {
            val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            context.packageManager.queryIntentActivities(intent, 0).mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                InstalledApp(pkg, info.loadLabel(context.packageManager).toString(), info.loadIcon(context.packageManager))
            }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
        }.getOrElse { emptyList() }
        loading = false
        db.selectedAppDao().observeTracked().collect { selected = it.map { app -> app.packageName }.toSet() }
    }
    val filtered = apps.filter { it.label.contains(search, true) || it.packageName.contains(search, true) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("Choose distracting apps", style = MaterialTheme.typography.headlineSmall)
        Text("Select any installed app. Changes apply while Xenith is running.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(vertical = 10.dp), label = { Text("Search apps, e.g. YouTube, Instagram, TikTok…") }, singleLine = true)
        if (loading) Text("Loading installed apps…") else if (filtered.isEmpty()) Text(if (apps.isEmpty()) "No launchable apps found." else "No apps match your search.")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            filtered.forEach { app ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.Image(bitmap = remember(app.packageName) { app.icon.toBitmap(72, 72).asImageBitmap() }, contentDescription = "${app.label} icon", modifier = Modifier.size(42.dp).clip(RoundedCornerShape(9.dp)))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(app.packageName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    androidx.compose.material3.Switch(checked = app.packageName in selected, onCheckedChange = { on ->
                        selected = if (on) selected + app.packageName else selected - app.packageName
                        scope.launch { if (on) db.selectedAppDao().upsert(SelectedAppEntity(app.packageName, app.label, true, System.currentTimeMillis())) else db.selectedAppDao().remove(app.packageName) }
                    }, modifier = Modifier.padding(end = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun SocialScreen() {
    val context = LocalContext.current
    val db = remember(context) { XenithDatabase.getInstance(context) }
    val repository = remember(context, db) { SupabaseCommunityRepository(context, db) }
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<CommunitySnapshot?>(null) }
    var displayName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var friendCode by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    suspend fun refresh() { snapshot = repository.loadSnapshot() }
    suspend fun perform(action: suspend () -> Unit) {
        busy = true
        message = ""
        try { action() } catch (error: Exception) { message = error.message ?: "Something went wrong. Please try again." }
        finally { busy = false }
    }

    LaunchedEffect(repository) {
        launch {
            XenithSupabase.authCallbackEvents.collect {
                perform { refresh(); password = "" }
            }
        }
        perform {
            if (repository.restoreSession() != null) refresh()
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Xenith Community", style = MaterialTheme.typography.headlineSmall)
        Text("Connect by Xenith ID and share your rhythm stats after accepting a request.", style = MaterialTheme.typography.bodyMedium)
        if (snapshot == null) {
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Create your account or sign in", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(displayName, { displayName = it }, Modifier.fillMaxWidth(), label = { Text("Name (for new account)") }, singleLine = true)
                OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text("Email") }, singleLine = true)
                OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, onClick = { scope.launch { perform {
                        val signedIn = repository.signUp(email, password, displayName)
                        if (signedIn) refresh() else message = "Account created. Check your email to verify it, then sign in."
                    } } }) { Text("Create account") }
                    OutlinedButton(enabled = !busy, onClick = { scope.launch { perform { repository.signIn(email, password); password = ""; refresh() } } }) { Text("Sign in") }
                }
                TextButton(enabled = !busy && email.isNotBlank(), onClick = { scope.launch { perform {
                    repository.resendSignUpConfirmation(email)
                    message = "A new confirmation email was sent. Open it on this device to return to Xenith."
                } } }) { Text("Resend confirmation email") }
            } }
        } else {
            val current = snapshot!!
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your Xenith ID", style = MaterialTheme.typography.titleMedium)
                Text(current.me.friendCode, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Share this ID with someone you want to connect with.", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Xenith ID", current.me.friendCode))
                        message = "Xenith ID copied."
                    }) { Text("Copy ID") }
                    TextButton(enabled = !busy, onClick = { scope.launch { perform { repository.signOut(); snapshot = null; password = "" } } }) { Text("Sign out") }
                }
            } }
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Connect with a friend", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(friendCode, { friendCode = it.uppercase().take(10) }, Modifier.weight(1f), label = { Text("Their Xenith ID") }, singleLine = true)
                    Button(enabled = !busy && friendCode.length == 10, onClick = { scope.launch { perform { repository.sendRequest(friendCode); friendCode = ""; refresh(); message = "Connection request sent." } } }) { Text("Connect") }
                }
                current.outgoing.forEach { Text("Request sent to ${it.other.displayName} · waiting for acceptance", style = MaterialTheme.typography.bodySmall) }
            } }
            if (current.incoming.isNotEmpty()) Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Connection requests", style = MaterialTheme.typography.titleMedium)
                current.incoming.forEach { request ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${request.other.displayName} wants to connect", Modifier.weight(1f))
                        TextButton(enabled = !busy, onClick = { scope.launch { perform { repository.respond(request.request.id, true); refresh() } } }) { Text("Accept") }
                        TextButton(enabled = !busy, onClick = { scope.launch { perform { repository.respond(request.request.id, false); refresh() } } }) { Text("Decline") }
                    }
                }
            } }
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Your consistency", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(enabled = !busy, onClick = { scope.launch { perform { refresh() } } }) { Text("Refresh") }
                }
                CommunityStatsLine(current.myStats)
            } }
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your connections", style = MaterialTheme.typography.titleMedium)
                if (current.friends.isEmpty()) Text("Accepted connections will appear here. Their statistics stay private until a request is accepted.", style = MaterialTheme.typography.bodySmall)
                current.friends.forEach { friend ->
                    Text(friend.profile.displayName, style = MaterialTheme.typography.titleSmall)
                    CommunityStatsLine(friend.stats)
                }
            } }
        }
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CommunityStatsLine(stats: CommunityStats) {
    Text("Habit score ${stats.habitScore} · ${stats.currentStreak} day streak", style = MaterialTheme.typography.bodyMedium)
    Text("Today: ${stats.screenTimeMinutes} min screen time · ${stats.completedBreaks} breaks · ${stats.overridesUsed} overrides", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SettingsScreen() {
    val context = LocalContext.current
    val preferences = remember(context) { XenithPreferences(context) }
    val db = remember(context) { XenithDatabase.getInstance(context) }
    val scope = rememberCoroutineScope()
    val config by preferences.rhythmConfigFlow.collectAsStateWithLifecycle(initialValue = RhythmConfig.PRODUCTION)
    var activeText by remember(config) { mutableStateOf((config.activeLimitMs / 1000).toString()) }
    var restText by remember(config) { mutableStateOf((config.restDurationMs / 1000).toString()) }
    var sleepStart by remember { mutableStateOf("23:00") }
    var sleepEnd by remember { mutableStateOf("07:00") }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val pair = preferences.loadSleepSchedule()
        sleepStart = MascotFormatter.formatTimeOfDay(pair.first); sleepEnd = MascotFormatter.formatTimeOfDay(pair.second)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Sleep schedule", style = MaterialTheme.typography.titleMedium)
            Text("24-hour times. Overnight windows are supported.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(sleepStart, { sleepStart = it }, Modifier.weight(1f), label = { Text("Bedtime") }, singleLine = true)
                OutlinedTextField(sleepEnd, { sleepEnd = it }, Modifier.weight(1f), label = { Text("Wake time") }, singleLine = true)
            }
            Button(onClick = { val a = parseClock(sleepStart); val b = parseClock(sleepEnd); if (a != null && b != null && a != b) scope.launch { preferences.saveSleepSchedule(a, b); message = "Sleep schedule saved" } else message = "Enter different times as HH:MM" }) { Text("Save schedule") }
        } }
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Account & settings", style = MaterialTheme.typography.titleMedium)
            Text("Xenith · Local profile", style = MaterialTheme.typography.bodyMedium)
            PermissionAction("Notifications", PermissionHelper.hasNotificationPermission(context)) { PermissionHelper.openNotificationSettings(context) }
            OutlinedButton(onClick = { PermissionHelper.openBatteryOptimizationSettings(context) }) { Text("Battery optimization settings") }
        } }
        if (BuildConfig.DEBUG) Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Debug Controls", style = MaterialTheme.typography.titleMedium)
            Text(if (config.isProductionDefault) "Production 45 / 23" else "TEST CONFIG ACTIVE", color = if (config.isProductionDefault) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            Button(onClick = { scope.launch { val c = RhythmConfig.FAST_TEST; AppDefaults.overrideForDebug(c.activeLimitMs, c.restDurationMs, c.gracePeriodMs, c.overrideHoldDurationMs); preferences.saveRhythmConfig(c); message = "15s / 30s test applied" } }, Modifier.fillMaxWidth()) { Text("Fast test · 15 sec active / 30 sec rest") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(activeText, { activeText = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Active seconds") }, singleLine = true)
                OutlinedTextField(restText, { restText = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Rest seconds") }, singleLine = true)
            }
            OutlinedButton(onClick = { val a = activeText.toLongOrNull(); val r = restText.toLongOrNull(); if (a != null && r != null && a > 0 && r > 0) scope.launch { val c = RhythmConfig(a * 1000, r * 1000, config.gracePeriodMs, config.overrideHoldDurationMs); AppDefaults.overrideForDebug(c.activeLimitMs, c.restDurationMs, c.gracePeriodMs, c.overrideHoldDurationMs); preferences.saveRhythmConfig(c); message = "Test timers applied" } else message = "Enter positive second values" }, Modifier.fillMaxWidth()) { Text("Apply timer pair") }
            OutlinedButton(onClick = { scope.launch { AppDefaults.resetToDefaults(); preferences.saveRhythmConfig(RhythmConfig.PRODUCTION); message = "Production 45 / 23 restored" } }, Modifier.fillMaxWidth()) { Text("Reset to production · 45 min / 23 min") }
            OutlinedButton(onClick = { if (PermissionHelper.hasOverlayPermission(context)) { if (!AppMonitorService.triggerRestNow(context)) message = "Start monitoring first" } else message = "Grant Display over other apps in Home permission health" }, Modifier.fillMaxWidth()) { Text("Trigger rest overlay now") }
            OutlinedButton(onClick = { scope.launch { db.selectedAppDao().upsert(SelectedAppEntity(AppDefaults.YOUTUBE_PACKAGE_NAME, "YouTube", true, System.currentTimeMillis())); message = "YouTube added to tracked apps" } }, Modifier.fillMaxWidth()) { Text("Add YouTube to tracked apps") }
            OutlinedButton(onClick = { scope.launch { val dayStart = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(); db.accountabilityEventDao().clearDebugEventsSince(dayStart); message = "Today’s Xenith debug events cleared; usage history kept" } }, Modifier.fillMaxWidth()) { Text("Clear today’s test logs") }
        } }
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
    }
}

private fun parseClock(text: String): Int? {
    val parts = text.trim().split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}
