package com.xenith.app.ui.mascot

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.xenith.app.R
import kotlinx.coroutines.delay

/**
 * Pure Jetpack Compose animated Xenith razorbill mascot using Canvas + Compose animations.
 *
 * Keeps an optional [customLottieRenderer] hook so a future Lottie JSON composition can be
 * swapped in cleanly without modifying callers.
 */
@Composable
fun XenithMascot(
    state: MascotState,
    modifier: Modifier = Modifier,
    customLottieRenderer: (@Composable (MascotState, Modifier) -> Unit)? = null,
) {
    if (customLottieRenderer != null) {
        customLottieRenderer(state, modifier)
        return
    }

    val mascotDescription = stringResource(R.string.mascot_content_description)
    val infinite = rememberInfiniteTransition(label = "xenith_mascot_infinite")

    // REST_ENTER spring bounce-in from top
    val enterOffsetY = remember { Animatable(0f) }
    val enterScale = remember { Animatable(1f) }

    // COMPLETE happy hop
    val hopOffsetY = remember { Animatable(0f) }

    LaunchedEffect(state) {
        when (state) {
            MascotState.REST_ENTER -> {
                enterOffsetY.snapTo(-0.55f)
                enterScale.snapTo(0.84f)
                enterOffsetY.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.42f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
                enterScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.50f,
                        stiffness = Spring.StiffnessMedium,
                    ),
                )
            }

            MascotState.COMPLETE -> {
                enterOffsetY.snapTo(0f)
                enterScale.snapTo(1f)
                while (true) {
                    hopOffsetY.animateTo(
                        targetValue = -0.14f,
                        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                    )
                    hopOffsetY.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.45f,
                            stiffness = Spring.StiffnessMedium,
                        ),
                    )
                    delay(900L)
                }
            }

            else -> {
                hopOffsetY.snapTo(0f)
                enterOffsetY.animateTo(0f, animationSpec = spring(stiffness = Spring.StiffnessMedium))
                enterScale.animateTo(1f, animationSpec = spring(stiffness = Spring.StiffnessMedium))
            }
        }
    }

    // Periodic 120ms blink for REST_IDLE and REST_ENTER
    var isBlinking by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state == MascotState.REST_IDLE || state == MascotState.REST_ENTER) {
            while (true) {
                delay(2_900L)
                isBlinking = true
                delay(120L)
                isBlinking = false
            }
        } else {
            isBlinking = false
        }
    }

    val breatheScale by infinite.animateFloat(
        initialValue = if (state == MascotState.SLEEP) 0.97f else 0.98f,
        targetValue = if (state == MascotState.SLEEP) 1.03f else 1.02f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (state == MascotState.SLEEP) 2_600 else 1_900,
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathe_scale",
    )

    val floatPhase by infinite.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "float_phase",
    )

    val shakePhase by infinite.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 90, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "shake_phase",
    )

    val warningPulse by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "warning_pulse",
    )

    val sleepZProgress by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sleep_z_progress",
    )

    val browDrop by animateFloatAsState(
        targetValue = when (state) {
            MascotState.OVERRIDE_HOLD -> 0.14f
            MascotState.OVERRIDE_USED -> 0.08f
            MascotState.SLEEP -> 0.04f
            MascotState.COMPLETE -> -0.06f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "brow_drop",
    )

    val slumpY by animateFloatAsState(
        targetValue = if (state == MascotState.OVERRIDE_USED) 0.10f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessLow),
        label = "slump_y",
    )

    val headTiltDeg by animateFloatAsState(
        targetValue = when (state) {
            MascotState.OVERRIDE_USED -> 8f
            MascotState.SLEEP -> -6f
            MascotState.COMPLETE -> -3f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessLow),
        label = "head_tilt",
    )

    val auraBaseColor by animateColorAsState(
        targetValue = when (state) {
            MascotState.REST_ENTER,
            MascotState.REST_IDLE -> Color(0xFF7B6CFF)
            MascotState.OVERRIDE_HOLD -> Color(0xFFFFA84B)
            MascotState.OVERRIDE_USED -> Color(0xFFFF6B7A)
            MascotState.SLEEP -> Color(0xFF5375C9)
            MascotState.COMPLETE -> Color(0xFF5BE09B)
        },
        animationSpec = tween(durationMillis = 320),
        label = "aura_color",
    )

    val eyeOpenFactor by animateFloatAsState(
        targetValue = if (isBlinking || state == MascotState.SLEEP) 0f else 1f,
        animationSpec = tween(durationMillis = 90),
        label = "eye_open",
    )

    Box(modifier = modifier.semantics { contentDescription = mascotDescription }) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.48f
            val headRadius = minOf(w, h) * 0.30f

            val stateFloatY = when (state) {
                MascotState.REST_IDLE -> floatPhase * h * 0.025f
                MascotState.SLEEP -> floatPhase * h * 0.012f
                else -> 0f
            }
            val shakeX = if (state == MascotState.OVERRIDE_HOLD) shakePhase * w * 0.018f else 0f
            val totalOffsetY = (enterOffsetY.value + hopOffsetY.value + slumpY) * h + stateFloatY
            val totalScale = when (state) {
                MascotState.REST_ENTER -> enterScale.value * breatheScale
                MascotState.REST_IDLE,
                MascotState.SLEEP -> breatheScale
                MascotState.OVERRIDE_USED -> 0.96f
                else -> 1f
            }
            val auraAlpha = when (state) {
                MascotState.OVERRIDE_HOLD -> warningPulse
                MascotState.COMPLETE -> 0.52f
                MascotState.OVERRIDE_USED -> 0.28f
                MascotState.SLEEP -> 0.24f
                else -> 0.36f
            }

            // Soft radial aura behind the mascot
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        auraBaseColor.copy(alpha = auraAlpha),
                        Color.Transparent,
                    ),
                    center = Offset(cx + shakeX, cy + totalOffsetY),
                    radius = minOf(w, h) * 0.50f,
                ),
                radius = minOf(w, h) * 0.50f,
                center = Offset(cx + shakeX, cy + totalOffsetY),
            )

            withTransform(
                transformBlock = {
                    translate(left = shakeX, top = totalOffsetY)
                    scale(scaleX = totalScale, scaleY = totalScale, pivot = Offset(cx, cy))
                    rotate(degrees = headTiltDeg, pivot = Offset(cx, cy))
                },
            ) {
                // Dark circular razorbill head + tapered beak silhouette
                val silhouetteColor = Color(0xFF09090F)
                val beakSilhouette = Path().apply {
                    moveTo(cx - headRadius * 0.58f, cy + headRadius * 0.44f)
                    lineTo(cx, cy + headRadius * 1.24f)
                    lineTo(cx + headRadius * 0.58f, cy + headRadius * 0.44f)
                    close()
                }
                drawPath(path = beakSilhouette, color = silhouetteColor)
                drawCircle(
                    color = silhouetteColor,
                    radius = headRadius,
                    center = Offset(cx, cy),
                )

                val strokeWidth = headRadius * 0.135f
                val strokeColor = Color(0xFFF7F8FC)
                val strokeStyle = Stroke(
                    width = strokeWidth,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )

                // Stroke 1: V-shaped brow
                val browBaseY = cy - headRadius * 0.12f + headRadius * browDrop
                val browCenterDip = when (state) {
                    MascotState.OVERRIDE_HOLD -> headRadius * 0.28f
                    MascotState.OVERRIDE_USED -> -headRadius * 0.08f
                    MascotState.COMPLETE -> headRadius * 0.10f
                    else -> headRadius * 0.20f
                }
                val browOuterDrop = if (state == MascotState.OVERRIDE_USED) headRadius * 0.12f else 0f
                val browPath = Path().apply {
                    moveTo(cx - headRadius * 0.68f, browBaseY + browOuterDrop)
                    lineTo(cx - headRadius * 0.28f, browBaseY)
                    lineTo(cx, browBaseY + browCenterDip)
                    lineTo(cx + headRadius * 0.28f, browBaseY)
                    lineTo(cx + headRadius * 0.68f, browBaseY + browOuterDrop)
                }
                drawPath(path = browPath, color = strokeColor, style = strokeStyle)

                // Stroke 2: Two eye dots (or closed arcs when blinking / sleeping)
                val eyeY = cy + headRadius * 0.10f + headRadius * (browDrop * 0.3f)
                val eyeOffsetX = headRadius * 0.40f
                val eyeRadius = headRadius * 0.095f

                if (eyeOpenFactor > 0.25f) {
                    val verticalScale = eyeOpenFactor.coerceIn(0.25f, 1f)
                    drawOval(
                        color = strokeColor,
                        topLeft = Offset(
                            cx - eyeOffsetX - eyeRadius,
                            eyeY - eyeRadius * verticalScale,
                        ),
                        size = Size(eyeRadius * 2f, eyeRadius * 2f * verticalScale),
                    )
                    drawOval(
                        color = strokeColor,
                        topLeft = Offset(
                            cx + eyeOffsetX - eyeRadius,
                            eyeY - eyeRadius * verticalScale,
                        ),
                        size = Size(eyeRadius * 2f, eyeRadius * 2f * verticalScale),
                    )
                } else {
                    val arcWidth = eyeRadius * 2.4f
                    val arcHeight = eyeRadius * 1.4f
                    drawArc(
                        color = strokeColor,
                        startAngle = 15f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(cx - eyeOffsetX - arcWidth / 2f, eyeY - arcHeight / 2f),
                        size = Size(arcWidth, arcHeight),
                        style = Stroke(width = strokeWidth * 0.72f, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = strokeColor,
                        startAngle = 15f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(cx + eyeOffsetX - arcWidth / 2f, eyeY - arcHeight / 2f),
                        size = Size(arcWidth, arcHeight),
                        style = Stroke(width = strokeWidth * 0.72f, cap = StrokeCap.Round),
                    )
                }

                // Stroke 3: Lower V-beak
                val beakLift = when (state) {
                    MascotState.COMPLETE -> -headRadius * 0.06f
                    MascotState.OVERRIDE_USED -> headRadius * 0.06f
                    else -> 0f
                }
                val beakPath = Path().apply {
                    moveTo(cx - headRadius * 0.54f, cy + headRadius * 0.36f + beakLift)
                    lineTo(cx - headRadius * 0.25f, cy + headRadius * 0.70f + beakLift)
                    lineTo(cx, cy + headRadius * 1.02f + beakLift)
                    lineTo(cx + headRadius * 0.25f, cy + headRadius * 0.70f + beakLift)
                    lineTo(cx + headRadius * 0.54f, cy + headRadius * 0.36f + beakLift)
                }
                drawPath(path = beakPath, color = strokeColor, style = strokeStyle)
            }

            // Rising faded "Z" glyphs in SLEEP state
            if (state == MascotState.SLEEP) {
                drawRisingSleepZs(
                    originX = cx + headRadius * 0.62f,
                    originY = cy - headRadius * 0.65f,
                    unit = headRadius * 0.30f,
                    progress = sleepZProgress,
                    color = Color(0xFFC7D5FF),
                )
            }
        }
    }
}

private fun DrawScope.drawRisingSleepZs(
    originX: Float,
    originY: Float,
    unit: Float,
    progress: Float,
    color: Color,
) {
    val stroke = unit * 0.20f
    repeat(3) { index ->
        val localProgress = (progress + index / 3f) % 1f
        val alpha = (1f - localProgress).coerceIn(0f, 1f) * 0.85f
        val sizeFactor = 0.65f + localProgress * 0.55f
        val zSize = unit * sizeFactor
        val driftX = originX + localProgress * unit * 1.6f + index * unit * 0.18f
        val driftY = originY - localProgress * unit * 2.8f

        val path = Path().apply {
            moveTo(driftX, driftY)
            lineTo(driftX + zSize, driftY)
            lineTo(driftX, driftY + zSize)
            lineTo(driftX + zSize, driftY + zSize)
        }
        drawPath(
            path = path,
            color = color.copy(alpha = alpha),
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
