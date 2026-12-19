package com.xenith.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.xenith.app.domain.ContinuousSessionStateMachine
import com.xenith.app.domain.RhythmConfig
import com.xenith.app.domain.SessionState
import com.xenith.app.ui.theme.XenithTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            XenithTheme {
                XenithDay1Screen()
            }
        }
    }
}

@Composable
fun XenithDay1Screen(
    config: RhythmConfig = AppDefaults.currentRhythmConfig,
    modifier: Modifier = Modifier,
) {
    val stateMachine = remember(config) { ContinuousSessionStateMachine(config) }
    val currentState = stateMachine.snapshot.state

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
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            StateMachineCard(currentState = currentState)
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
                        StateMachineCard(currentState = currentState)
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
        RazorbillEmblem(modifier = Modifier.size(64.dp))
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
private fun RazorbillEmblem(modifier: Modifier = Modifier) {
    val emblemDescription = stringResource(R.string.mascot_content_description)
    val auraColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)

    Canvas(
        modifier = modifier.semantics { contentDescription = emblemDescription },
    ) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.46f
        val headRadius = w * 0.36f

        drawCircle(
            color = auraColor,
            radius = w * 0.48f,
            center = Offset(cx, cy),
        )

        val beakSilhouette = Path().apply {
            moveTo(cx - headRadius * 0.58f, cy + headRadius * 0.46f)
            lineTo(cx, h * 0.90f)
            lineTo(cx + headRadius * 0.58f, cy + headRadius * 0.46f)
            close()
        }
        drawPath(path = beakSilhouette, color = Color(0xFF08080C))
        drawCircle(
            color = Color(0xFF08080C),
            radius = headRadius,
            center = Offset(cx, cy),
        )

        val strokeWidth = w * 0.048f
        val white = Color(0xFFF7F8FC)

        // 1. V-shaped brow
        val brow = Path().apply {
            moveTo(cx - headRadius * 0.68f, cy - headRadius * 0.14f)
            lineTo(cx - headRadius * 0.28f, cy - headRadius * 0.14f)
            lineTo(cx, cy + headRadius * 0.06f)
            lineTo(cx + headRadius * 0.28f, cy - headRadius * 0.14f)
            lineTo(cx + headRadius * 0.68f, cy - headRadius * 0.14f)
        }
        drawPath(
            path = brow,
            color = white,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // 2. Two eye dots
        val eyeRadius = w * 0.036f
        drawCircle(
            color = white,
            radius = eyeRadius,
            center = Offset(cx - headRadius * 0.40f, cy + headRadius * 0.06f),
        )
        drawCircle(
            color = white,
            radius = eyeRadius,
            center = Offset(cx + headRadius * 0.40f, cy + headRadius * 0.06f),
        )

        // 3. Lower V-beak
        val beak = Path().apply {
            moveTo(cx - headRadius * 0.54f, cy + headRadius * 0.36f)
            lineTo(cx - headRadius * 0.26f, cy + headRadius * 0.66f)
            lineTo(cx, h * 0.80f)
            lineTo(cx + headRadius * 0.26f, cy + headRadius * 0.66f)
            lineTo(cx + headRadius * 0.54f, cy + headRadius * 0.36f)
        }
        drawPath(
            path = beak,
            color = white,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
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
        XenithDay1Screen()
    }
}

@Preview(showBackground = true, widthDp = 840, heightDp = 640)
@Composable
private fun XenithTabletPreview() {
    XenithTheme(darkTheme = true) {
        XenithDay1Screen()
    }
}
