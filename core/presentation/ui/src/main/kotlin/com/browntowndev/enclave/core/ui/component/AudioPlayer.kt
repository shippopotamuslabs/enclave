package com.browntowndev.enclave.core.ui.component

import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import kotlinx.coroutines.delay
import java.util.Locale

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun AudioPlayer(
    localUri: String,
    contentDescription: String,
    autoPlay: Boolean = true,
    muted: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var isPlaying by remember(localUri, autoPlay) { mutableStateOf(autoPlay) }
    var isMuted by remember(localUri, muted) { mutableStateOf(muted) }
    val currentPositionState = remember { mutableLongStateOf(0L) }
    var currentPosition by currentPositionState
    val durationState = remember { mutableLongStateOf(0L) }
    var duration by durationState
    val isDraggingSliderState = remember { mutableStateOf(false) }
    var isDraggingSlider by isDraggingSliderState

    if (LocalInspectionMode.current) {
        MediaPreviewPlaceholder(
            contentDescription = contentDescription,
            icon = Icons.Default.MusicNote,
            modifier = modifier,
        )
        return
    }

    val context = LocalContext.current
    val playbackHandle = rememberAudioPlaybackHandle(context, localUri, autoPlay, isMuted)

    AudioPlayerEffects(
        audioPlayerEffectsArgs = AudioPlayerEffectsArgs(
            playbackHandle = playbackHandle,
            isPlaying = isPlaying,
            isMuted = isMuted,
            isDraggingSliderState = isDraggingSliderState,
            currentPositionState = currentPositionState,
            durationState = durationState,
        ),
    )

    val spec = EnclaveThemeAccessor.spec
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(spec.colors.mediaStage)
                .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        // Visualizer-like background
        AudioVisualizerBackground(
            isPlaying = isPlaying,
            modifier = Modifier.fillMaxSize(),
        )

        AudioPlayerContent(
            isMuted = isMuted,
            isPlaying = isPlaying,
            currentPosition = currentPosition,
            duration = duration,
            callbacks =
                AudioPlayerCallbacks(
                    onDragging = { isDraggingSlider = it },
                    onPositionChange = { currentPosition = it },
                    onSeekFinished = { playbackHandle.player.seekTo(currentPosition) },
                    onToggleMute = { isMuted = !isMuted },
                    onTogglePlay = { isPlaying = !isPlaying },
                ),
        )
    }
}

@Composable
private fun rememberAudioPlaybackHandle(
    context: Context,
    localUri: String,
    autoPlay: Boolean,
    isMuted: Boolean,
): ExoAudioPlaybackHandle =
    remember(localUri) {
        ExoAudioPlaybackHandle(context, localUri, autoPlay, isMuted)
    }

private data class AudioPlayerEffectsArgs(
    val playbackHandle: ExoAudioPlaybackHandle,
    val isPlaying: Boolean,
    val isMuted: Boolean,
    val isDraggingSliderState: androidx.compose.runtime.State<Boolean>,
    val currentPositionState: androidx.compose.runtime.MutableLongState,
    val durationState: androidx.compose.runtime.MutableLongState,
)

@Composable
private fun AudioPlayerEffects(
    audioPlayerEffectsArgs: AudioPlayerEffectsArgs,
) {
    LaunchedEffect(audioPlayerEffectsArgs.playbackHandle) {
        while (true) {
            if (!audioPlayerEffectsArgs.isDraggingSliderState.value) {
                audioPlayerEffectsArgs.currentPositionState.value = audioPlayerEffectsArgs.playbackHandle.player.currentPosition
                audioPlayerEffectsArgs.durationState.value = audioPlayerEffectsArgs.playbackHandle.player.duration.coerceAtLeast(0L)
            }
            delay(500)
        }
    }
    LaunchedEffect(audioPlayerEffectsArgs.isPlaying, audioPlayerEffectsArgs.playbackHandle) {
        audioPlayerEffectsArgs.playbackHandle.playWhenReady = audioPlayerEffectsArgs.isPlaying
    }
    LaunchedEffect(audioPlayerEffectsArgs.isMuted, audioPlayerEffectsArgs.playbackHandle) {
        audioPlayerEffectsArgs.playbackHandle.volume = if (audioPlayerEffectsArgs.isMuted) 0f else 1f
    }
    DisposableEffect(audioPlayerEffectsArgs.playbackHandle) {
        onDispose { audioPlayerEffectsArgs.playbackHandle.release() }
    }
}

private class AudioPlayerCallbacks(
    val onDragging: (Boolean) -> Unit,
    val onPositionChange: (Long) -> Unit,
    val onSeekFinished: () -> Unit,
    val onToggleMute: () -> Unit,
    val onTogglePlay: () -> Unit,
)

@Composable
private fun AudioPlayerContent(
    isMuted: Boolean,
    isPlaying: Boolean,
    currentPosition: Long,
    duration: Long,
    callbacks: AudioPlayerCallbacks,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AudioHeroIcon()
        Spacer(modifier = Modifier.height(48.dp))
        AudioProgressSection(
            currentPosition = currentPosition,
            duration = duration,
            onDragging = callbacks.onDragging,
            onPositionChange = callbacks.onPositionChange,
            onSeekFinished = callbacks.onSeekFinished,
        )
        Spacer(modifier = Modifier.height(24.dp))
        AudioControlsRow(
            isMuted = isMuted,
            isPlaying = isPlaying,
            onToggleMute = callbacks.onToggleMute,
            onTogglePlay = callbacks.onTogglePlay,
        )
    }
}

@Composable
private fun AudioHeroIcon() {
    val spec = EnclaveThemeAccessor.spec
    Surface(
        modifier =
            Modifier
                .size(120.dp)
                .clip(CircleShape),
        color = spec.colors.onMedia.copy(alpha = 0.1f),
        border = androidx.compose.foundation.BorderStroke(1.dp, spec.colors.onMedia.copy(alpha = 0.2f)),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = spec.colors.onMedia,
            )
        }
    }
}

@Composable
private fun AudioProgressSection(
    currentPosition: Long,
    duration: Long,
    onDragging: (Boolean) -> Unit,
    onPositionChange: (Long) -> Unit,
    onSeekFinished: () -> Unit,
) {
    val spec = EnclaveThemeAccessor.spec
    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = if (duration > 0) currentPosition.toFloat() / duration.toFloat() else 0f,
            onValueChange = {
                onDragging(true)
                onPositionChange((it * duration).toLong())
            },
            onValueChangeFinished = {
                onSeekFinished()
                onDragging(false)
            },
            colors =
                SliderDefaults.colors(
                    thumbColor = spec.colors.onMedia,
                    activeTrackColor = spec.colors.accent,
                    inactiveTrackColor = spec.colors.onMedia.copy(alpha = 0.2f),
                ),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDuration(currentPosition),
                style = spec.typography.bodySmall,
                color = spec.colors.onMedia.copy(alpha = 0.7f),
            )
            Text(
                text = formatDuration(duration),
                style = spec.typography.bodySmall,
                color = spec.colors.onMedia.copy(alpha = 0.7f),
            )
        }
    }
}

@Composable
private fun AudioControlsRow(
    isMuted: Boolean,
    isPlaying: Boolean,
    onToggleMute: () -> Unit,
    onTogglePlay: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth(),
    ) {
        AudioMuteButton(isMuted = isMuted, onToggleMute = onToggleMute)

        Spacer(modifier = Modifier.width(32.dp))

        AudioPlayPauseButton(isPlaying = isPlaying, onTogglePlay = onTogglePlay)

        Spacer(modifier = Modifier.width(32.dp))

        // Placeholder for more controls if needed
        Box(modifier = Modifier.size(48.dp))
    }
}

@Composable
private fun AudioMuteButton(
    isMuted: Boolean,
    onToggleMute: () -> Unit,
) {
    IconButton(
        onClick = onToggleMute,
        modifier = Modifier.size(48.dp),
    ) {
        Icon(
            imageVector = audioMuteIcon(isMuted),
            contentDescription = audioMuteDescription(isMuted),
            tint = EnclaveThemeAccessor.spec.colors.onMedia,
        )
    }
}

private fun audioMuteIcon(isMuted: Boolean): androidx.compose.ui.graphics.vector.ImageVector =
    if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp

private fun audioMuteDescription(isMuted: Boolean): String =
    if (isMuted) "Unmute" else "Mute"

@Composable
private fun AudioPlayPauseButton(
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
) {
    val spec = EnclaveThemeAccessor.spec
    IconButton(
        onClick = onTogglePlay,
        modifier =
            Modifier
                .size(80.dp)
                .background(spec.colors.onMedia, CircleShape),
    ) {
        Icon(
            imageVector = audioPlayIcon(isPlaying),
            contentDescription = audioPlayDescription(isPlaying),
            tint = spec.colors.mediaStage,
            modifier = Modifier.size(48.dp),
        )
    }
}

private fun audioPlayIcon(isPlaying: Boolean): androidx.compose.ui.graphics.vector.ImageVector =
    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow

private fun audioPlayDescription(isPlaying: Boolean): String =
    if (isPlaying) "Pause" else "Play"

@Composable
private fun AudioVisualizerBackground(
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

private fun formatDuration(millis: Long): String {
    val totalSeconds = millis / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
}

private class ExoAudioPlaybackHandle(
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

