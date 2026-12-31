package com.browntowndev.enclave.core.ui.component

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.ui.graphics.vector.ImageVector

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
