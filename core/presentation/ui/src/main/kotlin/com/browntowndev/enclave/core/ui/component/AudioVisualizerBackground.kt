package com.browntowndev.enclave.core.ui.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun AudioVisualizerBackground(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "audio_visualizer")
    val pulseState =
        infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = if (isPlaying) 1.2f else 1f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween<Float>(1000, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "pulse",
        )
    val accent = EnclaveThemeAccessor.colors.accent

    // ENC-1107: pulseState is read in the draw phase so the infinite
    // transition redraws instead of recomposing this composable every
    // frame. The gradient built here is identical to the previous
    // composition-phase Brush at every pulse value.
    Box(
        modifier =
            modifier.drawWithCache {
                onDrawBehind {
                    drawRect(
                        brush =
                            Brush.radialGradient(
                                colors =
                                    listOf(
                                        accent.copy(alpha = 0.15f * pulseState.value),
                                        Color.Transparent,
                                    ),
                            ),
                    )
                }
            },
    )
}
