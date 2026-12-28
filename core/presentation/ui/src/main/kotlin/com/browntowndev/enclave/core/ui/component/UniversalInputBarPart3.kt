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
        val isSending = voiceIsSending(hasSendableContent, speechState)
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

internal enum class VoiceTrailingClick { Send, Stop, Mic }

/**
 * The one resolved trailing action for the current voice/generation state
 * (ENC-1251): icon, tint, description, enabled, and click outcome travel as
 * a single value, so the UI consumes one resolution instead of re-deriving
 * mode, click, and enabled separately. Recording keeps the Stop icon but
 * clicks the mic control; generating with an empty field clicks Stop; text
 * in the field sends even while a turn is active.
 *
 * Construction is restricted to [resolveVoiceTrailingAction] (ENC-1251
 * review F4): the private constructor plus this factory mean callers cannot
 * assemble combinations the resolver never produces, such as a Stop icon
 * that clicks Send. There is deliberately no `copy()`.
 */
internal class VoiceTrailingAction private constructor(
    val icon: ImageVector,
    val tintRole: StandardTrailingActionTint,
    val description: String,
    val enabled: Boolean,
    val click: VoiceTrailingClick,
) {
    internal companion object {
        fun create(
            icon: ImageVector,
            tintRole: StandardTrailingActionTint,
            description: String,
            enabled: Boolean,
            click: VoiceTrailingClick,
        ): VoiceTrailingAction = VoiceTrailingAction(icon, tintRole, description, enabled, click)
    }
}

internal fun resolveVoiceTrailingAction(
    isGenerating: Boolean,
    isRecording: Boolean,
    sending: Boolean,
    canStop: Boolean,
    isGlobalInferenceBlocked: Boolean,
): VoiceTrailingAction = when {
    isRecording ->
        VoiceTrailingAction.create(
            icon = Icons.Default.Stop,
            tintRole = StandardTrailingActionTint.Error,
            description = "Stop",
            enabled = true,
            click = VoiceTrailingClick.Mic,
        )
    sending ->
        VoiceTrailingAction.create(
            icon = Icons.AutoMirrored.Filled.Send,
            tintRole = StandardTrailingActionTint.Primary,
            description = "Send",
            // The on-device lock is held by this turn. Send steers it; it does not start another load.
            enabled = isGenerating || !isGlobalInferenceBlocked,
            click = VoiceTrailingClick.Send,
        )
    isGenerating ->
        VoiceTrailingAction.create(
            icon = Icons.Default.Stop,
            tintRole = StandardTrailingActionTint.Error,
            description = "Stop",
            enabled = canStop,
            click = VoiceTrailingClick.Stop,
        )
    else ->
        VoiceTrailingAction.create(
            icon = Icons.Default.Mic,
            tintRole = StandardTrailingActionTint.Resting,
            description = "Voice input",
            enabled = !isGlobalInferenceBlocked,
            click = VoiceTrailingClick.Mic,
        )
}

private fun voiceIsRecording(speechState: SpeechState): Boolean = speechState.isActiveCaptureInput

private fun voiceIsSending(
    hasSendableContent: Boolean,
    speechState: SpeechState,
): Boolean = hasSendableContent && !speechState.isActiveVoiceInput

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


