package com.example.ui.presence

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.state.PresenceMode
import com.example.ui.theme.AmberAttention
import com.example.ui.theme.CrimsonRisk
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.CyanPresence
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

@Composable
fun PresenceOrb(
    mode: PresenceMode,
    amplitude: Float,
    reducedMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    orbSize: Dp = 264.dp,
    showFloorReflection: Boolean = true,
    forceVisible: Boolean = false,
    moodColor: Color? = null
) {
    val visible = forceVisible || (mode != PresenceMode.WORKING && mode != PresenceMode.SLEEP)
    val orbCd = stringResource(R.string.cd_presence_orb)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) + scaleIn(spring(stiffness = 440f, dampingRatio = 0.78f), initialScale = 0.35f),
        exit = fadeOut(tween(150)) + scaleOut(tween(160, easing = FastOutSlowInEasing), targetScale = 0.12f),
        modifier = modifier
    ) {
        val smoothAmp by animateFloatAsState(
            targetValue = amplitude.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 60),
            label = "orb_amp"
        )

        val transition = rememberInfiniteTransition(label = "orb_loop")
        val rotSlow by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 18000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_rot_slow"
        )
        val rotReverse by transition.animateFloat(
            initialValue = 360f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 11000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_rot_rev"
        )
        val breath by transition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.05f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (mode == PresenceMode.SPEAKING) 900 else 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orb_breath"
        )

        val accentColor = when (mode) {
            PresenceMode.ERROR -> CrimsonRisk
            PresenceMode.LISTENING -> moodColor ?: CyanPresence
            PresenceMode.SPEAKING -> moodColor ?: CyanMuted
            else -> moodColor ?: CyanPresence
        }

        val scaleFactor = if (reducedMotion) {
            1f + smoothAmp * 0.04f
        } else {
            when (mode) {
                PresenceMode.SPEAKING -> (0.94f + smoothAmp * 0.18f) * breath
                PresenceMode.LISTENING -> (0.96f + smoothAmp * 0.12f) * breath
                PresenceMode.ERROR -> 0.96f
                else -> 0.94f + (breath - 0.94f) * 0.6f
            }
        }

        val tiltAngle = if (reducedMotion) 0f else sin((rotSlow * PI / 180f).toFloat()) * when (mode) {
            PresenceMode.SPEAKING -> 6.5f
            PresenceMode.LISTENING -> 3.5f
            else -> 2f
        }

        val interactionSource = remember { MutableInteractionSource() }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(orbSize)
                    .testTag("presence_orb_button")
                    .semantics { contentDescription = orbCd }
                    .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxR = size.minDimension / 2f
                    val glowStrength = when (mode) {
                        PresenceMode.SPEAKING -> 0.42f + smoothAmp * 0.24f
                        PresenceMode.LISTENING -> 0.34f + smoothAmp * 0.18f
                        PresenceMode.ERROR -> 0.36f
                        else -> 0.24f
                    }

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = glowStrength),
                                Color(0xFF1472FF).copy(alpha = glowStrength * 0.38f),
                                Color.Transparent
                            ),
                            center = center,
                            radius = maxR
                        ),
                        radius = maxR,
                        center = center
                    )

                    val arcR1 = maxR * 0.91f
                    val arcTopLeft1 = Offset(center.x - arcR1, center.y - arcR1)
                    val arcSize1 = Size(arcR1 * 2f, arcR1 * 2f)
                    val rAngle = if (reducedMotion) 0f else rotSlow

                    drawArc(
                        color = accentColor.copy(alpha = 0.48f),
                        startAngle = rAngle + 20f,
                        sweepAngle = 78f,
                        useCenter = false,
                        topLeft = arcTopLeft1,
                        size = arcSize1,
                        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = accentColor.copy(alpha = 0.32f),
                        startAngle = rAngle + 145f,
                        sweepAngle = 92f,
                        useCenter = false,
                        topLeft = arcTopLeft1,
                        size = arcSize1,
                        style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = Color(0xFF5CA8FF).copy(alpha = 0.35f),
                        startAngle = rAngle + 275f,
                        sweepAngle = 60f,
                        useCenter = false,
                        topLeft = arcTopLeft1,
                        size = arcSize1,
                        style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
                    )

                    val dotRingR = maxR * 0.96f
                    val dotCount = 56
                    val dotOffset = if (reducedMotion) 0f else (rotReverse * PI / 180f).toFloat()
                    for (i in 0 until dotCount) {
                        val theta = (i.toFloat() / dotCount) * (2f * PI).toFloat() + dotOffset
                        val band = sin(theta * 2f)
                        if (band > -0.2f) {
                            val px = center.x + cos(theta) * dotRingR
                            val py = center.y + sin(theta) * dotRingR
                            drawCircle(
                                color = accentColor.copy(alpha = (0.18f + 0.38f * band).coerceIn(0f, 0.56f)),
                                radius = if (i % 4 == 0) 1.6.dp.toPx() else 0.9.dp.toPx(),
                                center = Offset(px, py)
                            )
                        }
                    }

                    val innerArcR = maxR * 0.83f
                    val innerTL = Offset(center.x - innerArcR, center.y - innerArcR)
                    val innerSz = Size(innerArcR * 2f, innerArcR * 2f)
                    val rAngle2 = if (reducedMotion) 0f else rotReverse
                    drawArc(
                        color = accentColor.copy(alpha = if (mode == PresenceMode.SPEAKING) 0.72f else 0.38f),
                        startAngle = rAngle2 + 10f,
                        sweepAngle = 115f,
                        useCenter = false,
                        topLeft = innerTL,
                        size = innerSz,
                        style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = Color(0xFF7B61FF).copy(alpha = 0.25f),
                        startAngle = rAngle2 + 190f,
                        sweepAngle = 95f,
                        useCenter = false,
                        topLeft = innerTL,
                        size = innerSz,
                        style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                Image(
                    painter = painterResource(id = R.drawable.capitain_orb_core),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth(1.0f)
                        .aspectRatio(760f / 564f)
                        .alpha(if (mode == PresenceMode.ERROR) 0.72f else 1f)
                        .graphicsLayer {
                            scaleX = scaleFactor
                            scaleY = scaleFactor
                            rotationZ = tiltAngle
                        }
                )

                if (mode == PresenceMode.ERROR) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    CrimsonRisk.copy(alpha = 0.28f),
                                    AmberAttention.copy(alpha = 0.14f),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = size.minDimension * 0.45f
                            ),
                            radius = size.minDimension * 0.45f,
                            center = center
                        )
                    }
                }
            }

            if (showFloorReflection) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .height(34.dp)
                ) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val floorGlow = (0.28f + smoothAmp * 0.34f).coerceIn(0.2f, 0.75f)

                    drawOval(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = floorGlow),
                                accentColor.copy(alpha = floorGlow * 0.22f),
                                Color.Transparent
                            ),
                            center = Offset(cx, cy),
                            radius = size.width * 0.34f
                        ),
                        topLeft = Offset(cx - size.width * 0.36f, cy - size.height * 0.42f),
                        size = Size(size.width * 0.72f, size.height * 0.84f)
                    )

                    listOf(0.96f to 0.26f, 0.76f to 0.42f, 0.56f to 0.62f).forEach { (wRatio, alpha) ->
                        val w = size.width * wRatio
                        val h = size.height * (0.45f + (1f - wRatio) * 0.25f)
                        drawOval(
                            color = accentColor.copy(alpha = alpha * if (mode == PresenceMode.SPEAKING) 1.15f else 0.7f),
                            topLeft = Offset(cx - w / 2f, cy - h / 2f),
                            size = Size(w, h),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun VoiceWaveformBar(
    mode: PresenceMode,
    amplitude: Float,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    moodColor: Color? = null
) {
    val active = mode == PresenceMode.LISTENING || mode == PresenceMode.SPEAKING
    val smoothAmp by animateFloatAsState(
        targetValue = when {
            active -> amplitude.coerceIn(0.18f, 1f)
            mode == PresenceMode.WORKING -> 0.35f
            else -> 0.04f
        },
        animationSpec = tween(durationMillis = 70),
        label = "wave_amp"
    )
    val transition = rememberInfiniteTransition(label = "wave_loop")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )
    val barColor = when (mode) {
        PresenceMode.ERROR -> CrimsonRisk
        else -> moodColor ?: CyanPresence
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
    ) {
        val count = 49
        val mid = (count - 1) / 2f
        val step = size.width / count
        val barWidth = (step * 0.42f).coerceIn(2.dp.toPx(), 4.dp.toPx())
        val cy = size.height / 2f
        val maxHalfH = size.height * 0.46f

        for (i in 0 until count) {
            val dist = (i - mid) / mid
            val envelope = exp(-(dist * dist) * 5.2f)
            val dynamicWave = if (reducedMotion || !active) {
                0.35f + 0.65f * envelope
            } else {
                0.28f + 0.72f * abs(sin(phase + i * 0.52f)) * abs(cos(phase * 0.6f - i * 0.28f))
            }
            val barHalfH = (1.5.dp.toPx() + maxHalfH * envelope * smoothAmp * dynamicWave)
                .coerceAtMost(maxHalfH)
            val x = i * step + (step - barWidth) / 2f
            val alpha = (0.28f + 0.72f * envelope * (if (active) 1f else 0.55f)).coerceIn(0f, 1f)
            drawRoundRect(
                color = barColor.copy(alpha = alpha),
                topLeft = Offset(x, cy - barHalfH),
                size = Size(barWidth, barHalfH * 2f),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}
