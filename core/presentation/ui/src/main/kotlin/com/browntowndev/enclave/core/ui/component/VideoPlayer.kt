package com.browntowndev.enclave.core.ui.component

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import kotlinx.coroutines.delay
import androidx.annotation.OptIn as AndroidXOptIn

// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@AndroidXOptIn(UnstableApi::class)
@Composable
fun VideoPlayer(
    localUri: String,
    contentDescription: String,
    autoPlay: Boolean = false,
    controlsEnabled: Boolean = true,
    muted: Boolean = true,
    modifier: Modifier = Modifier,
    playerFactory: (Context, String, Boolean, Boolean) -> VideoPlaybackHandle = ::createVideoPlaybackHandle,
    playerContent: @Composable (Player, Modifier) -> Unit = { player, contentModifier ->
        DefaultVideoPlayerContent(
            player = player,
            modifier = contentModifier,
        )
    },
) {
    var isPlaying by remember(localUri, autoPlay) { mutableStateOf(autoPlay) }
    var isMuted by remember(localUri, muted) { mutableStateOf(muted) }
    var controlsVisible by remember(localUri) { mutableStateOf(true) }
    var videoAspectRatio by remember { mutableStateOf(1f) }

    if (LocalInspectionMode.current) {
        MediaPreviewPlaceholder(
            contentDescription = contentDescription,
            icon = Icons.Default.Movie,
            modifier = modifier,
        )
        return
    }

    val context = LocalContext.current
    val playbackHandle =
        remember(localUri) {
            playerFactory(context, localUri, autoPlay, muted)
        }

    VideoPlayerEffects(
        videoPlayerEffectsArgs = VideoPlayerEffectsArgs(
            isPlaying = isPlaying,
            isMuted = isMuted,
            controlsEnabled = controlsEnabled,
            playbackHandle = playbackHandle,
            onControlsVisibleChange = { controlsVisible = it },
            onAspectRatioChange = { videoAspectRatio = it },
        ),
    )

    Box(
        modifier =
            modifier
                .background(EnclaveThemeAccessor.colors.mediaStage)
                .then(videoPlayerToggleModifier(controlsEnabled = controlsEnabled, onTogglePlay = { isPlaying = !isPlaying }))
                .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        VideoPlayerInnerBox(
            player = playbackHandle.player,
            state =
                VideoPlayerUiState(
                    controlsEnabled = controlsEnabled,
                    controlsVisible = controlsVisible,
                    isPlaying = isPlaying,
                    isMuted = isMuted,
                    aspectRatio = videoAspectRatio,
                ),
            callbacks =
                VideoPlayerControlCallbacks(
                    onTogglePlay = { isPlaying = !isPlaying },
                    onToggleMute = { isMuted = !isMuted },
                ),
            playerContent = playerContent,
        )
    }
}

@Composable
private fun videoPlayerToggleModifier(
    controlsEnabled: Boolean,
    onTogglePlay: () -> Unit,
): Modifier =
    if (controlsEnabled) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onTogglePlay,
        )
    } else {
        Modifier
    }

private data class VideoPlayerUiState(
    val controlsEnabled: Boolean,
    val controlsVisible: Boolean,
    val isPlaying: Boolean,
    val isMuted: Boolean,
    val aspectRatio: Float,
)

private class VideoPlayerControlCallbacks(
    val onTogglePlay: () -> Unit,
    val onToggleMute: () -> Unit,
)

@Composable
private fun VideoPlayerInnerBox(
    player: Player,
    state: VideoPlayerUiState,
    callbacks: VideoPlayerControlCallbacks,
    playerContent: @Composable (Player, Modifier) -> Unit,
) {
    Box(
        modifier =
            Modifier
                .aspectRatio(state.aspectRatio)
                .fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        playerContent(
            player,
            Modifier.fillMaxSize(),
        )
        VideoPlayerControls(
            videoPlayerControlsArgs = VideoPlayerControlsArgs(
                controlsEnabled = state.controlsEnabled,
                controlsVisible = state.controlsVisible,
                isPlaying = state.isPlaying,
                isMuted = state.isMuted,
                onTogglePlay = callbacks.onTogglePlay,
                onToggleMute = callbacks.onToggleMute,
            ),
        )
    }
}

private data class VideoPlayerEffectsArgs(
    val isPlaying: Boolean,
    val isMuted: Boolean,
    val controlsEnabled: Boolean,
    val playbackHandle: VideoPlaybackHandle,
    val onControlsVisibleChange: (Boolean) -> Unit,
    val onAspectRatioChange: (Float) -> Unit,
)

@Composable
private fun VideoPlayerEffects(
    videoPlayerEffectsArgs: VideoPlayerEffectsArgs,
) {
    LaunchedEffect(videoPlayerEffectsArgs.isPlaying, videoPlayerEffectsArgs.controlsEnabled) {
        videoPlayerEffectsArgs.onControlsVisibleChange(videoPlayerEffectsArgs.controlsEnabled)
        if (videoPlayerEffectsArgs.isPlaying && videoPlayerEffectsArgs.controlsEnabled) {
            delay(CONTROL_FADE_DELAY_MILLIS)
            videoPlayerEffectsArgs.onControlsVisibleChange(false)
        }
    }

    LaunchedEffect(videoPlayerEffectsArgs.isPlaying, videoPlayerEffectsArgs.playbackHandle) {
        videoPlayerEffectsArgs.playbackHandle.playWhenReady = videoPlayerEffectsArgs.isPlaying
    }

    LaunchedEffect(videoPlayerEffectsArgs.isMuted, videoPlayerEffectsArgs.playbackHandle) {
        videoPlayerEffectsArgs.playbackHandle.volume = if (videoPlayerEffectsArgs.isMuted) 0f else 1f
    }

    DisposableEffect(videoPlayerEffectsArgs.playbackHandle.player) {
        val listener = videoSizeListener(videoPlayerEffectsArgs.onAspectRatioChange)
        videoPlayerEffectsArgs.playbackHandle.player.addListener(listener)

        val initialSize = videoPlayerEffectsArgs.playbackHandle.player.videoSize
        if (initialSize.width > 0 && initialSize.height > 0) {
            videoPlayerEffectsArgs.onAspectRatioChange(aspectRatioFor(initialSize))
        }

        onDispose {
            videoPlayerEffectsArgs.playbackHandle.player.removeListener(listener)
        }
    }

    DisposableEffect(videoPlayerEffectsArgs.playbackHandle) {
        onDispose { videoPlayerEffectsArgs.playbackHandle.release() }
    }
}

private fun videoSizeListener(onAspectRatioChange: (Float) -> Unit): Player.Listener =
    object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                onAspectRatioChange(aspectRatioFor(videoSize))
            }
        }
    }

private fun aspectRatioFor(videoSize: VideoSize): Float =
    (videoSize.width.toFloat() / videoSize.height.toFloat()) * videoSize.pixelWidthHeightRatio

private data class VideoPlayerControlsArgs(
    val controlsEnabled: Boolean,
    val controlsVisible: Boolean,
    val isPlaying: Boolean,
    val isMuted: Boolean,
    val onTogglePlay: () -> Unit,
    val onToggleMute: () -> Unit,
)

@Composable
private fun androidx.compose.foundation.layout.BoxScope.VideoPlayerControls(
    videoPlayerControlsArgs: VideoPlayerControlsArgs,
) {
    if (videoPlayerControlsArgs.controlsEnabled) {
        VideoPlayPauseButton(
            controlsVisible = videoPlayerControlsArgs.controlsVisible,
            isPlaying = videoPlayerControlsArgs.isPlaying,
            onTogglePlay = videoPlayerControlsArgs.onTogglePlay,
        )
        VideoMuteButton(isMuted = videoPlayerControlsArgs.isMuted, onToggleMute = videoPlayerControlsArgs.onToggleMute)
    }
}

@AndroidXOptIn(UnstableApi::class)
@Composable
internal fun DefaultVideoPlayerContent(
    player: Player,
    modifier: Modifier = Modifier,
) {
    val shutterColor = EnclaveThemeAccessor.colors.mediaStage.toArgb()
    AndroidView(
        factory = { viewContext ->
            PlayerView(viewContext).apply {
                useController = false
                this.player = player
                setShutterBackgroundColor(shutterColor)
            }
        },
        update = { playerView ->
            playerView.player = player
        },
        modifier = modifier,
    )
}
