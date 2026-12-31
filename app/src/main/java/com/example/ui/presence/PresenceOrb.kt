package com.example.ui.presence

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.state.PresenceMode
import com.example.ui.theme.AmberAttention
import com.example.ui.theme.CrimsonRisk
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.CyanPresence
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.TitaniumPrimary
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun PresenceOrb(
    mode: PresenceMode,
    amplitude: Float,
    reducedMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visible = mode != PresenceMode.WORKING && mode != PresenceMode.SLEEP
    val orbCd = stringResource(R.string.cd_presence_orb)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + scaleIn(spring(stiffness = 520f, dampingRatio = 0.78f), initialScale = 0.35f),
        exit = fadeOut(tween(150)) + scaleOut(tween(160, easing = FastOutSlowInEasing), targetScale = 0.1f),
        modifier = modifier
    ) {
        val targetSize = when (mode) {
            PresenceMode.IDLE -> 58.dp
            PresenceMode.LISTENING -> 108.dp
            PresenceMode.SPEAKING -> 116.dp
            PresenceMode.ERROR -> 72.dp
            else -> 0.dp
        }
        val sizeDp by animateDpAsState(
            targetValue = targetSize,
            animationSpec = spring(stiffness = 340f, dampingRatio = 0.76f),
            label = "orb_size"
        )
        val smoothAmp by animateFloatAsState(
            targetValue = amplitude.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 65),
            label = "orb_amp"
        )

        val transition = rememberInfiniteTransition(label = "orb_loop")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = if (mode == PresenceMode.SPEAKING) 1600 else 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_phase"
        )
        val pulse by transition.animateFloat(
            initialValue = 0.92f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orb_pulse"
        )

        val accentColor = when (mode) {
            PresenceMode.ERROR -> CrimsonRisk
            PresenceMode.IDLE -> CyanPresence.copy(alpha = 0.85f)
            PresenceMode.LISTENING -> CyanPresence
            PresenceMode.SPEAKING -> CyanMuted
            else -> AmberAttention
        }

        val secondaryColor = when (mode) {
            PresenceMode.ERROR -> AmberAttention
            else -> TitaniumPrimary
        }

        val interactionSource = remember { MutableInteractionSource() }
        val effectiveSurface = MaterialTheme.colorScheme.background

        Box(
            modifier = Modifier
                .size(maxOf(sizeDp, 56.dp))
                .clip(CircleShape)
                .testTag("presence_orb_button")
                .semantics { contentDescription = orbCd }
                .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxR = size.minDimension / 2f
                val voiceBoost = if (reducedMotion) {
                    if (mode == PresenceMode.SPEAKING) 1f + smoothAmp * 0.12f else 1f
                } else {
                    when (mode) {
                        PresenceMode.SPEAKING -> 0.78f + smoothAmp * 0.44f
                        PresenceMode.LISTENING -> pulse + smoothAmp * 0.2f
                        PresenceMode.ERROR -> pulse * 0.98f
                        else -> 0.92f + 0.04f * sin(phase)
                    }
                }
                val coreR = (maxR * 0.34f * voiceBoost).coerceAtMost(maxR * 0.62f)

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (mode == PresenceMode.SPEAKING) 0.38f + smoothAmp * 0.25f else 0.22f),
                            accentColor.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = maxR
                    ),
                    radius = maxR,
                    center = center
                )

                val outerRingR = (maxR * 0.74f).coerceAtLeast(coreR + 6f)
                val segments = 64
                val wavePath = Path()
                for (i in 0..segments) {
                    val theta = (i.toFloat() / segments) * (2f * PI).toFloat()
                    val harmonic = if (reducedMotion) {
                        0f
                    } else {
                        val ampFactor = when (mode) {
                            PresenceMode.SPEAKING -> 0.05f + smoothAmp * 0.16f
                            PresenceMode.LISTENING -> 0.03f + smoothAmp * 0.09f
                            PresenceMode.ERROR -> 0.045f
                            else -> 0.015f
                        }
                        maxR * ampFactor * (
                            sin(theta * 3f + phase) * 0.65f +
                                cos(theta * 5f - phase * 1.4f) * 0.35f
                            )
                    }
                    val r = (outerRingR + harmonic).coerceIn(maxR * 0.35f, maxR * 0.96f)
                    val x = center.x + cos(theta) * r
                    val y = center.y + sin(theta) * r
                    if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                }
                wavePath.close()

                drawPath(
                    path = wavePath,
                    color = accentColor.copy(alpha = if (mode == PresenceMode.IDLE) 0.55f else 0.92f),
                    style = Stroke(width = if (mode == PresenceMode.SPEAKING) 2.6.dp.toPx() else 1.8.dp.toPx(), cap = StrokeCap.Round)
                )

                if (mode == PresenceMode.LISTENING || mode == PresenceMode.SPEAKING) {
                    val innerWaveR = maxR * 0.54f
                    val tickCount = 24
                    for (t in 0 until tickCount) {
                        val a = (t.toFloat() / tickCount) * (2f * PI).toFloat() + if (reducedMotion) 0f else phase * 0.25f
                        val gain = if (reducedMotion) 0.15f else 0.2f + smoothAmp * (0.4f + 0.6f * kotlin.math.abs(sin(t * 0.9f + phase)))
                        val r1 = innerWaveR
                        val r2 = innerWaveR + (maxR * 0.11f * gain)
                        drawLine(
                            color = secondaryColor.copy(alpha = (0.35f + gain * 0.5f).coerceIn(0f, 0.95f)),
                            start = Offset(center.x + cos(a) * r1, center.y + sin(a) * r1),
                            end = Offset(center.x + cos(a) * r2, center.y + sin(a) * r2),
                            strokeWidth = 1.4.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }

                drawCircle(
                    color = effectiveSurface,
                    radius = coreR * 1.12f,
                    center = center
                )

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            secondaryColor.copy(alpha = 0.95f),
                            accentColor.copy(alpha = 0.92f),
                            ObsidianVoid.copy(alpha = 0.9f)
                        ),
                        center = Offset(center.x - coreR * 0.16f, center.y - coreR * 0.16f),
                        radius = coreR * 1.15f
                    ),
                    radius = coreR,
                    center = center
                )

                drawCircle(
                    color = accentColor.copy(alpha = 0.65f),
                    radius = coreR * 0.52f,
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx())
                )
            }
        }
    }
}
