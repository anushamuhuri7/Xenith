package com.xenith.app.ui.mascot

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xenith.app.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MascotOverlayScreen(
    mascotState: MascotState,
    remainingMs: Long,
    totalDurationMs: Long,
    overrideHoldDurationMs: Long = 5_000L,
    onReturnHome: () -> Unit,
    onOverrideHoldChanged: (Boolean) -> Unit,
    onEmergencyOverrideCompleted: () -> Unit,
    onDismissComplete: () -> Unit,
    modifier: Modifier = Modifier,
    customLottieRenderer: (@Composable (MascotState, Modifier) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val holdProgress = remember { Animatable(0f) }
    var isHolding by remember { mutableStateOf(false) }

    val targetRingProgress = MascotFormatter.calculateProgress(remainingMs, totalDurationMs)
    val animatedRingProgress by animateFloatAsState(
        targetValue = targetRingProgress,
        animationSpec = tween(durationMillis = 450),
        label = "countdown_ring_progress",
    )

    val countdownText = MascotFormatter.formatCountdown(remainingMs)
    val ringColor = when (mascotState) {
        MascotState.OVERRIDE_HOLD -> Color(0xFFFFA84B)
        MascotState.OVERRIDE_USED -> Color(0xFFFF6B7A)
        MascotState.SLEEP -> Color(0xFF7FA4FF)
        MascotState.COMPLETE -> Color(0xFF6CE5A4)
        else -> MaterialTheme.colorScheme.primary
    }

    val titleRes = when (mascotState) {
        MascotState.SLEEP -> R.string.overlay_title_sleep
        MascotState.OVERRIDE_HOLD -> R.string.overlay_title_override_hold
        MascotState.OVERRIDE_USED -> R.string.overlay_title_override_used
        MascotState.COMPLETE -> R.string.overlay_title_complete
        else -> R.string.overlay_title_rest
    }

    val subtitleRes = when (mascotState) {
        MascotState.SLEEP -> R.string.overlay_subtitle_sleep
        MascotState.OVERRIDE_HOLD -> R.string.overlay_subtitle_override_hold
        MascotState.OVERRIDE_USED -> R.string.overlay_subtitle_override_used
        MascotState.COMPLETE -> R.string.overlay_subtitle_complete
        else -> R.string.overlay_subtitle_rest
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = Color(0xEE0B0C12),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 440.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_tagline).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = ringColor,
                )

                Text(
                    text = stringResource(titleRes),
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color(0xFFF5F6FC),
                    textAlign = TextAlign.Center,
                )

                // Countdown Ring + Animated Mascot
                Box(
                    modifier = Modifier.size(236.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokePx = 10.dp.toPx()
                        val inset = strokePx / 2f
                        val arcSize = Size(size.width - strokePx, size.height - strokePx)

                        drawArc(
                            color = Color.White.copy(alpha = 0.12f),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )

                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = (animatedRingProgress * 360f).coerceIn(0f, 360f),
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                    }

                    XenithMascot(
                        state = mascotState,
                        modifier = Modifier.size(164.dp),
                        customLottieRenderer = customLottieRenderer,
                    )
                }

                // AnimatedContent timer digits
                AnimatedContent(
                    targetState = countdownText,
                    transitionSpec = {
                        (slideInVertically { height -> height / 2 } + fadeIn(tween(180))) togetherWith
                            (slideOutVertically { height -> -height / 2 } + fadeOut(tween(160)))
                    },
                    label = "overlay_timer_digits",
                ) { digits ->
                    Text(
                        text = digits,
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFFFFF),
                        letterSpacing = 2.sp,
                    )
                }

                Text(
                    text = stringResource(subtitleRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFC2C6DA),
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(8.dp))

                if (mascotState == MascotState.COMPLETE) {
                    Button(
                        onClick = onDismissComplete,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(text = stringResource(R.string.overlay_action_done))
                    }
                } else {
                    FilledTonalButton(
                        onClick = onReturnHome,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color(0xFF232638),
                            contentColor = Color(0xFFF3F4FA),
                        ),
                    ) {
                        Text(text = stringResource(R.string.overlay_action_return_home))
                    }

                    // 5-second friction-gated Emergency Override hold button
                    if (mascotState != MascotState.OVERRIDE_USED) {
                        val holdSecondsRemaining = (
                            ((1f - holdProgress.value) * overrideHoldDurationMs + 999L) / 1_000L
                            ).toInt().coerceAtLeast(0)

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF1A1520))
                                .pointerInput(overrideHoldDurationMs) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        isHolding = true
                                        onOverrideHoldChanged(true)

                                        val holdJob = scope.launch {
                                            holdProgress.animateTo(
                                                targetValue = 1f,
                                                animationSpec = tween(
                                                    durationMillis = overrideHoldDurationMs.toInt(),
                                                    easing = LinearEasing,
                                                ),
                                            )
                                            if (holdProgress.value >= 0.999f) {
                                                isHolding = false
                                                onOverrideHoldChanged(false)
                                                onEmergencyOverrideCompleted()
                                            }
                                        }

                                        waitForUpOrCancellation()
                                        if (holdJob.isActive) {
                                            holdJob.cancel()
                                            isHolding = false
                                            onOverrideHoldChanged(false)
                                            scope.launch {
                                                holdProgress.animateTo(
                                                    targetValue = 0f,
                                                    animationSpec = spring(
                                                        dampingRatio = 0.55f,
                                                        stiffness = Spring.StiffnessMediumLow,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            // Animated fill progress bar
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(holdProgress.value.coerceIn(0f, 1f))
                                    .align(Alignment.CenterStart)
                                    .background(Color(0xFFB34452).copy(alpha = 0.85f)),
                            )

                            val label = if (isHolding) {
                                stringResource(
                                    R.string.overlay_override_holding,
                                    holdSecondsRemaining,
                                )
                            } else {
                                stringResource(
                                    R.string.overlay_override_button,
                                    (overrideHoldDurationMs / 1_000L).toInt(),
                                )
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFFFFD6DC),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Helper to transition an overlay entrance from [MascotState.REST_ENTER] into [MascotState.REST_IDLE].
 */
@Composable
fun RememberRestEnterToIdle(
    currentState: MascotState,
    onSetIdle: () -> Unit,
) {
    LaunchedEffect(currentState) {
        if (currentState == MascotState.REST_ENTER) {
            delay(850L)
            onSetIdle()
        }
    }
}
