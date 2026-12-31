package com.browntowndev.enclave.core.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.R
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDisabledActionTooltip
import com.browntowndev.enclave.core.ui.component.enclave.rememberEnclaveDisabledClick
import com.browntowndev.enclave.core.ui.theme.EnclaveTokens

@Composable
internal fun VoiceTrailingProgressIndicator(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.size(EnclaveTokens.trailingActionSize),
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
    // so the icon tint does. Empty field during generation is Stop.
    // Text in the field is Send, including while a turn is active.
    val action = resolveVoiceTrailingAction(
        isGenerating = voiceSendMicActionArgs.isGenerating,
        isRecording = voiceSendMicActionArgs.isRecording,
        sending = voiceSendMicActionArgs.sending,
        canStop = voiceSendMicActionArgs.canStop,
        isGlobalInferenceBlocked = voiceSendMicActionArgs.isGlobalInferenceBlocked,
    )
    StandardTrailingAction(
        onClick = {
            when (action.click) {
                VoiceTrailingClick.Send -> voiceSendMicActionArgs.onSendAction()
                VoiceTrailingClick.Stop -> if (voiceSendMicActionArgs.canStop) voiceSendMicActionArgs.onStop()
                VoiceTrailingClick.Mic -> voiceSendMicActionArgs.onMicClick()
            }
        },
        icon = action.icon,
        enabled = action.enabled,
        tint = action.tintRole,
        description = action.description,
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
