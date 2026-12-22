package com.browntowndev.enclave.core.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.media.isActiveCaptureInput
import com.browntowndev.enclave.application.port.media.isActiveVoiceInput

/**
 * A shared trailing action that handles swapping between Mic, Send, and Stop buttons
 * based on the current speech and generation states.
 */
// ENC-943 (LongParameterList, 15 params): Compose hoisting: parameters are this composable's state/callback surface; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun UniversalVoiceTrailingAction(
    inputText: String,
    speechState: SpeechState,
    isGenerating: Boolean,
    canStop: Boolean,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onMicClick: () -> Unit,
    modifier: Modifier = Modifier,
    isGlobalInferenceBlocked: Boolean = false,
    hasSendableContent: Boolean = inputText.isNotBlank(),
    onCollapse: (() -> Unit)? = null,
    onLiveVoiceClick: (() -> Unit)? = null,
    isLiveVoiceEnabled: Boolean = true,
    isExpanded: Boolean = false,
    onExpandToggle: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    if (speechState is SpeechState.Transcribing) {
        VoiceTrailingProgressIndicator(modifier = modifier)
    } else {
        val isRecording = voiceIsRecording(speechState)
        val isSending = voiceIsSending(hasSendableContent, isGenerating, speechState)
        val showLiveVoiceButton = voiceShowsLiveButton(onLiveVoiceClick, isSending, isGenerating, speechState)

        Row(
            modifier = modifier.animateContentSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VoiceExpandToggleAction(
                visible = isSending && onExpandToggle != null,
                isExpanded = isExpanded,
                onExpandToggle = {
                    if (isExpanded) focusManager.clearFocus()
                    onExpandToggle?.invoke()
                },
            )
            AnimatedContent(
                targetState = isSending,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "SendMicTransition",
            ) { sending ->
                VoiceSendMicAction(
                    voiceSendMicActionArgs = VoiceSendMicActionArgs(
                        sending = sending,
                        isGenerating = isGenerating,
                        isRecording = isRecording,
                        canStop = canStop,
                        isGlobalInferenceBlocked = isGlobalInferenceBlocked,
                        onStop = onStop,
                        onMicClick = onMicClick,
                        onSendAction = {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                        onCollapse?.invoke()
                        onSend(inputText)
                    },
                    ),
                )
            }

            if (showLiveVoiceButton) {
                VoiceLiveActionButton(
                    isLiveVoiceEnabled = isLiveVoiceEnabled,
                    onLiveVoiceClick = onLiveVoiceClick,
                )
            }
        }
    }
}

private fun voiceIsRecording(speechState: SpeechState): Boolean = speechState.isActiveCaptureInput

private fun voiceIsSending(
    hasSendableContent: Boolean,
    isGenerating: Boolean,
    speechState: SpeechState,
): Boolean = hasSendableContent && !isGenerating && !speechState.isActiveVoiceInput

private fun voiceShowsLiveButton(
    onLiveVoiceClick: (() -> Unit)?,
    isSending: Boolean,
    isGenerating: Boolean,
    speechState: SpeechState,
): Boolean =
    onLiveVoiceClick != null &&
        !isSending &&
        !isGenerating &&
        !speechState.isActiveVoiceInput

internal fun voiceActionIcon(
    isGenerating: Boolean,
    isRecording: Boolean,
    sending: Boolean,
): androidx.compose.ui.graphics.vector.ImageVector =
    when {
        isGenerating || isRecording -> Icons.Default.Stop
        sending -> Icons.AutoMirrored.Filled.Send
        else -> Icons.Default.Mic
    }

internal fun voiceActionTintRole(
    isRecording: Boolean,
    isGenerating: Boolean,
    sending: Boolean,
): StandardTrailingActionTint =
    when {
        isRecording || isGenerating -> StandardTrailingActionTint.Error
        sending -> StandardTrailingActionTint.Primary
        else -> StandardTrailingActionTint.Resting
    }

internal fun voiceActionDescription(
    isGenerating: Boolean,
    isRecording: Boolean,
    sending: Boolean,
): String =
    when {
        isGenerating || isRecording -> "Stop"
        sending -> "Send"
        else -> "Voice input"
    }

internal fun voiceActionEnabled(
    isGenerating: Boolean,
    isRecording: Boolean,
    canStop: Boolean,
    sending: Boolean,
    isGlobalInferenceBlocked: Boolean,
): Boolean {
    val stopEnabled = (isGenerating && canStop) || isRecording
    val micEnabled = !isGenerating && !isRecording && !isGlobalInferenceBlocked
    val sendEnabled = sending && !isGenerating && !isRecording && !isGlobalInferenceBlocked
    return stopEnabled || micEnabled || sendEnabled
}
