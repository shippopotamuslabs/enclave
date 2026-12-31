package com.browntowndev.enclave.core.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.enclaveFilledIconButtonColors
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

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
        FilledIconButton(
            onClick = onTogglePlay,
            modifier =
                Modifier
                    .align(Alignment.Center)
                    .size(64.dp),
            shape = CircleShape,
            colors =
                enclaveFilledIconButtonColors(
                    containerColor = EnclaveThemeAccessor.colors.mediaStage.copy(alpha = 0.52f),
                    contentColor = EnclaveThemeAccessor.colors.onMedia,
                ),
        ) {
            Icon(
                imageVector = mediaPlayPauseIcon(isPlaying),
                contentDescription = videoPlayDescription(isPlaying),
                tint = EnclaveThemeAccessor.colors.onMedia,
                modifier = Modifier.size(38.dp),
            )
        }
    }
}

private fun videoPlayDescription(isPlaying: Boolean): String =
    if (isPlaying) "Pause video" else "Play video"

@Composable
internal fun androidx.compose.foundation.layout.BoxScope.VideoMuteButton(
    isMuted: Boolean,
    onToggleMute: () -> Unit,
) {
    IconButton(
        onClick = onToggleMute,
        modifier =
            Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
                .size(30.dp),
    ) {
        Icon(
            imageVector = mediaMuteIcon(isMuted),
            contentDescription = if (isMuted) "Unmute video" else "Mute video",
            tint = EnclaveThemeAccessor.colors.onMedia,
            modifier = Modifier.size(20.dp),
        )
    }
}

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
