package com.browntowndev.enclave.core.ui.component

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import androidx.annotation.OptIn as AndroidXOptIn

@Composable
internal fun androidx.compose.foundation.layout.BoxScope.VideoPlayPauseButton(
    controlsVisible: Boolean,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
) {
    AnimatedVisibility(
        visible = controlsVisible || !isPlaying,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.Center),
    ) {
        EnclaveIconButton(
            onClick = onTogglePlay,
            icon = videoPlayIcon(isPlaying),
            contentDescription = videoPlayDescription(isPlaying),
            modifier = Modifier.align(Alignment.Center),
            size = 64.dp,
            backgroundColor = EnclaveThemeAccessor.colors.mediaStage.copy(alpha = 0.52f),
            iconTint = EnclaveThemeAccessor.colors.onMedia,
            shape = CircleShape,
            iconSize = 38.dp,
        )
    }
}

private fun videoPlayIcon(isPlaying: Boolean): androidx.compose.ui.graphics.vector.ImageVector =
    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow

private fun videoPlayDescription(isPlaying: Boolean): String =
    if (isPlaying) "Pause video" else "Play video"

@Composable
internal fun androidx.compose.foundation.layout.BoxScope.VideoMuteButton(
    isMuted: Boolean,
    onToggleMute: () -> Unit,
) {
    EnclaveIconButton(
        onClick = onToggleMute,
        icon = videoMuteIcon(isMuted),
        contentDescription = videoMuteDescription(isMuted),
        modifier =
            Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp),
        size = 30.dp,
        backgroundColor = null,
        iconTint = EnclaveThemeAccessor.colors.onMedia,
        iconSize = 20.dp,
    )
}

private fun videoMuteIcon(isMuted: Boolean): androidx.compose.ui.graphics.vector.ImageVector =
    if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp

private fun videoMuteDescription(isMuted: Boolean): String =
    if (isMuted) "Unmute video" else "Mute video"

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

internal fun createVideoPlaybackHandle(
    context: Context,
    localUri: String,
    autoPlay: Boolean,
    muted: Boolean,
): VideoPlaybackHandle =
    ExoVideoPlaybackHandle(
        context = context,
        localUri = localUri,
        autoPlay = autoPlay,
        muted = muted,
    )

interface VideoPlaybackHandle {
    val player: Player
    var playWhenReady: Boolean
    var volume: Float

    fun release()
}

private class ExoVideoPlaybackHandle(
    context: Context,
    localUri: String,
    autoPlay: Boolean,
    muted: Boolean,
) : VideoPlaybackHandle {
    override val player: ExoPlayer =
        ExoPlayer.Builder(context).build().apply {
            val audioAttributes =
                AudioAttributes
                    .Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build()
            setAudioAttributes(audioAttributes, true)

            setMediaItem(MediaItem.fromUri(localUri.toUri()))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = autoPlay
            volume = if (muted) 0f else 1f
            prepare()
        }

    override var playWhenReady: Boolean
        get() = player.playWhenReady
        set(value) {
            player.playWhenReady = value
        }

    override var volume: Float
        get() = player.volume
        set(value) {
            player.volume = value
        }

    override fun release() {
        player.release()
    }
}

internal const val CONTROL_FADE_DELAY_MILLIS = 1_000L

/**
 * Staged video-player chrome for screenshot tests (ENC-1048): the live
 * [VideoPlayer] needs an ExoPlayer, so the play/pause and mute controls
 * render over the spec `mediaStage` ground here.
 */
@Composable
internal fun VideoPlayerChromePreviewContent() {
    Box(
        modifier =
            Modifier
                .size(320.dp, 240.dp)
                .background(EnclaveThemeAccessor.colors.mediaStage),
    ) {
        VideoPlayPauseButton(
            controlsVisible = true,
            isPlaying = false,
            onTogglePlay = {},
        )
        VideoMuteButton(
            isMuted = true,
            onToggleMute = {},
        )
    }
}
