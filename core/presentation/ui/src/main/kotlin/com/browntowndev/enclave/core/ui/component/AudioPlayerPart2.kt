package com.browntowndev.enclave.core.ui.component

import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.browntowndev.enclave.core.ui.component.enclave.enclaveFilledIconButtonColors
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import java.util.Locale

@Composable
internal fun AudioPlayPauseButton(
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
) {
    val spec = EnclaveThemeAccessor.spec
    FilledIconButton(
        onClick = onTogglePlay,
        modifier = Modifier.size(80.dp),
        shape = CircleShape,
        colors =
            enclaveFilledIconButtonColors(
                containerColor = spec.colors.onMedia,
                contentColor = spec.colors.mediaStage,
            ),
    ) {
        Icon(
            imageVector = mediaPlayPauseIcon(isPlaying),
            contentDescription = audioPlayDescription(isPlaying),
            tint = spec.colors.mediaStage,
            modifier = Modifier.size(48.dp),
        )
    }
}

internal fun mediaPlayPauseIcon(isPlaying: Boolean): androidx.compose.ui.graphics.vector.ImageVector =
    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow

internal fun mediaMuteIcon(isMuted: Boolean): androidx.compose.ui.graphics.vector.ImageVector =
    if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp

private fun audioPlayDescription(isPlaying: Boolean): String =
    if (isPlaying) "Pause" else "Play"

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

internal fun formatDuration(millis: Long): String {
    val totalSeconds = millis / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
}

internal class ExoAudioPlaybackHandle(
    context: Context,
    localUri: String,
    autoPlay: Boolean,
    muted: Boolean,
) {
    val player: ExoPlayer =
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(localUri.toUri()))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = autoPlay
            volume = if (muted) 0f else 1f
            prepare()
        }

    var playWhenReady: Boolean
        get() = player.playWhenReady
        set(value) {
            player.playWhenReady = value
        }

    var volume: Float
        get() = player.volume
        set(value) {
            player.volume = value
        }

    fun release() {
        player.release()
    }
}
