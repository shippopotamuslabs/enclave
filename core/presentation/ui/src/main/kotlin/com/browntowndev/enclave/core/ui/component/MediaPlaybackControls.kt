package com.browntowndev.enclave.core.ui.component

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
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.enclaveFilledIconButtonColors
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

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
