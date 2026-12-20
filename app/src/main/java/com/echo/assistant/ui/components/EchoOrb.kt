package com.echo.assistant.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.echo.assistant.domain.model.VoiceState
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun EchoOrb(
    voiceState: VoiceState,
    audioLevel: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 172.dp
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    val infinite = rememberInfiniteTransition(label = "orb")
    val breathe by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (voiceState == VoiceState.THINKING) 1400 else 6500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spin"
    )
    val ripple by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ripple"
    )

    val smoothedAudio by animateFloatAsState(
        targetValue = if (voiceState == VoiceState.LISTENING) audioLevel else 0f,
        animationSpec = tween(110),
        label = "audio"
    )

    val stateDesc = when (voiceState) {
        VoiceState.IDLE -> "Echo assistant orb, idle. Double tap to start listening."
        VoiceState.LISTENING -> "Echo is listening. Double tap to stop."
        VoiceState.THINKING -> "Echo is thinking."
        VoiceState.SPEAKING -> "Echo is speaking. Double tap to interrupt."
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .semantics { contentDescription = stateDesc }
            .clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseRadius = (this.size.minDimension / 2f) * 0.52f
            val scale = when (voiceState) {
                VoiceState.IDLE -> breathe
                VoiceState.LISTENING -> 1.0f + smoothedAudio * 0.34f
                VoiceState.THINKING -> 1.02f
                VoiceState.SPEAKING -> 0.98f + (sin(ripple * Math.PI * 2).toFloat() * 0.06f)
            }
            val coreRadius = baseRadius * scale

            // Outer ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = if (voiceState == VoiceState.IDLE) 0.25f else 0.45f),
                        secondary.copy(alpha = 0.16f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = coreRadius * 1.85f
                ),
                radius = coreRadius * 1.85f,
                center = center
            )

            if (voiceState == VoiceState.SPEAKING || voiceState == VoiceState.LISTENING) {
                val ringAlpha = (1f - ripple) * 0.55f
                drawCircle(
                    color = secondary.copy(alpha = ringAlpha),
                    radius = coreRadius + (coreRadius * 0.72f * ripple),
                    center = center,
                    style = Stroke(width = 3f)
                )
            }

            rotate(degrees = spin, pivot = center) {
                val offset = Offset(
                    center.x + cos(Math.toRadians(spin.toDouble())).toFloat() * coreRadius * 0.3f,
                    center.y + sin(Math.toRadians(spin.toDouble())).toFloat() * coreRadius * 0.3f
                )
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = if (voiceState == VoiceState.THINKING) {
                            listOf(secondary, Color.White.copy(alpha = 0.9f), primary)
                        } else {
                            listOf(primary, secondary)
                        },
                        start = center - Offset(coreRadius, coreRadius),
                        end = offset + Offset(coreRadius, coreRadius)
                    ),
                    radius = coreRadius,
                    center = center
                )
            }

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.36f),
                        Color.Transparent
                    ),
                    center = center - Offset(coreRadius * 0.28f, coreRadius * 0.28f),
                    radius = coreRadius * 0.75f
                ),
                radius = coreRadius,
                center = center
            )
        }
    }
}
