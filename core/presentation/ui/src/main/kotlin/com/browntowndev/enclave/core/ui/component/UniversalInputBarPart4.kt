package com.browntowndev.enclave.core.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.core.ui.R
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDisabledActionTooltip
import com.browntowndev.enclave.core.ui.component.enclave.rememberEnclaveDisabledClick
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens

@Composable
internal fun VoiceTrailingProgressIndicator(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.size(EnclaveNeoTokens.trailingActionSize),
        contentAlignment = Alignment.Center,
    ) {
        EnclaveCircularProgressIndicator(modifier = Modifier.size(24.dp))
    }
}

@Composable
internal fun VoiceExpandToggleAction(
    visible: Boolean,
    isExpanded: Boolean,
    onExpandToggle: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandHorizontally(),
        exit = fadeOut() + shrinkHorizontally(),
    ) {
        val expandCollapseIcon =
            painterResource(
                id = if (isExpanded) R.drawable.collapse_content else R.drawable.expand_content,
            )
        StandardTrailingAction(
            painter = expandCollapseIcon,
            onClick = onExpandToggle,
            description = if (isExpanded) "Collapse" else "Expand",
        )
    }
}

internal data class VoiceSendMicActionArgs(
    val sending: Boolean,
    val isGenerating: Boolean,
    val isRecording: Boolean,
    val canStop: Boolean,
    val isGlobalInferenceBlocked: Boolean,
    val onStop: () -> Unit,
    val onMicClick: () -> Unit,
    val onSendAction: () -> Unit,
)

@Composable
internal fun VoiceSendMicAction(
    voiceSendMicActionArgs: VoiceSendMicActionArgs,
) {
    // Naked treatment (ENC-976): no container carries the state,
    // so the icon tint does — the role picks error for the stop
    // action while recording/generating, primary for send, and
    // resting for the mic; StandardTrailingAction resolves it.
    StandardTrailingAction(
        onClick = {
            when {
                voiceSendMicActionArgs.isGenerating -> if (voiceSendMicActionArgs.canStop) voiceSendMicActionArgs.onStop()
                voiceSendMicActionArgs.isRecording -> voiceSendMicActionArgs.onMicClick()
                voiceSendMicActionArgs.sending -> voiceSendMicActionArgs.onSendAction()
                else -> voiceSendMicActionArgs.onMicClick()
            }
        },
        icon = voiceActionIcon(voiceSendMicActionArgs.isGenerating, voiceSendMicActionArgs.isRecording, voiceSendMicActionArgs.sending),
        enabled =
            voiceActionEnabled(voiceSendMicActionArgs
                
                
                
                .isGenerating, voiceSendMicActionArgs
                
                
                .isRecording, voiceSendMicActionArgs
                .canStop, voiceSendMicActionArgs.sending, voiceSendMicActionArgs.isGlobalInferenceBlocked),
        tint = voiceActionTintRole(voiceSendMicActionArgs.isRecording, voiceSendMicActionArgs.isGenerating, voiceSendMicActionArgs.sending),
        description =
            voiceActionDescription(voiceSendMicActionArgs.isGenerating, voiceSendMicActionArgs.isRecording, voiceSendMicActionArgs.sending),
    )
}

@Composable
internal fun VoiceLiveActionButton(
    isLiveVoiceEnabled: Boolean,
    onLiveVoiceClick: (() -> Unit)?,
) {
    EnclaveDisabledActionTooltip(
        enabled = isLiveVoiceEnabled,
        disabledReason = if (isLiveVoiceEnabled) null else "Assign a Live Voice provider in Settings",
    ) {
        val handleLiveVoiceClick =
            rememberEnclaveDisabledClick(
                enabled = isLiveVoiceEnabled,
                onEnabledClick = { onLiveVoiceClick?.invoke() },
            )
        StandardTrailingAction(
            onClick = handleLiveVoiceClick,
            icon = Icons.Default.GraphicEq,
            enabled = isLiveVoiceEnabled,
            // Enabled live voice is the active-state case of the
            // §2 bar rule: the Primary role, still naked
            // (ENC-976). Disabled keeps the standard alpha.
            tint = StandardTrailingActionTint.Primary,
            description = "Live voice",
        )
    }
}

private const val SOUND_WAVE_HISTORY_SIZE = 100

@Composable
fun SoundWave(
    state: SpeechState.Listening,
    modifier: Modifier = Modifier,
) {
    val history = remember { WaveformHistory(SOUND_WAVE_HISTORY_SIZE) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val silenceColor = MaterialTheme.colorScheme.surfaceVariant

    LaunchedEffect(state.volume) {
        val amplified = (state.volume * 8f).coerceIn(0f, 1f)
        // Each emission is recorded twice, matching the previous append.
        history.append(amplified)
        history.append(amplified)
    }

    Canvas(
        modifier = modifier.fillMaxSize(),
    ) {
        val barStepPx =
            waveformBarStepPx(WaveformBarMetrics.barWidth.toPx(), WaveformBarMetrics.spacing.toPx())
        val maxBars = waveformMaxBars(size.width, barStepPx, minimumOne = false)
        val displayCount = minOf(history.size, maxBars)
        val windowStart = history.windowStart(displayCount)

        drawWaveformBars(
            displayCount = displayCount,
            activeColor = primaryColor,
            silenceColor = silenceColor,
        ) { index ->
            history[windowStart + index]
        }
    }
}

/**
 * A standardized thumbnail for image or video attachments in an input bar.
 */
@Composable
fun UniversalImageAttachment(
    uri: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    isVideo: Boolean = false,
) {
    Box(
        modifier =
            modifier
                .size(80.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (isVideo) {
            VideoThumbnail(
                videoUri = uri,
                contentDescription = contentDescription ?: "Reference video thumbnail",
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AsyncImage(
                model = uri,
                contentDescription = contentDescription ?: "Attached image preview",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }

        Surface(
            color = Color.Black.copy(alpha = 0.6f),
            shape = CircleShape,
            modifier =
                Modifier
                    .padding(4.dp)
                    .size(24.dp)
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .clickable(onClick = onClear),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Clear attachment",
                tint = Color.White,
                modifier = Modifier.padding(4.dp),
            )
        }
    }
}
