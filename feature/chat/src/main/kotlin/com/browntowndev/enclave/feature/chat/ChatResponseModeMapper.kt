package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode

/**
 * Builds the domain dispatch type [ChatResponseMode] from ephemeral UI state
 * at send time. Invalid combinations (OTHER without override) are blocked here.
 *
 * ENC-654: both slot chips (FAST, THINKING) dispatch the collapsed
 * [ChatResponseMode.Default]; the menu entries stay until ENC-649.
 */
object ChatResponseModeMapper {
    fun fromSelection(
        selectedMode: ChatModeUi,
        override: ChatModelOverride?,
        seatOverrides: Map<com.browntowndev.enclave.domain.model.inference.ModelType, ChatModelOverride> = emptyMap(),
    ): ChatResponseMode =
        when (selectedMode) {
            ChatModeUi.FAST -> ChatResponseMode.Default
            ChatModeUi.THINKING -> ChatResponseMode.Default
            ChatModeUi.COUNCIL -> ChatResponseMode.Council(seatOverrides = seatOverrides)
            ChatModeUi.OTHER ->
                ChatResponseMode.Other(
                    modelOverride =
                        requireNotNull(override) {
                            "Cannot send in OTHER mode without a selected preset"
                        },
                )
        }
}
