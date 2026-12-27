package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.Mode

/**
 * Maps between presentation [ChatModeUi] and domain [Mode].
 *
 * ENC-1270: the UI enum collapsed FAST/THINKING into [ChatModeUi.DEFAULT];
 * DEFAULT dispatches as [Mode.DEFAULT].
 */
object ChatModeMapper {
    fun ChatModeUi.toDomain(): Mode =
        when (this) {
            ChatModeUi.DEFAULT -> Mode.DEFAULT
            ChatModeUi.COUNCIL -> Mode.COUNCIL
            ChatModeUi.OTHER -> Mode.OTHER
        }

    fun Mode.toUi(): ChatModeUi =
        when (this) {
            Mode.DEFAULT -> ChatModeUi.DEFAULT
            Mode.COUNCIL -> ChatModeUi.COUNCIL
            Mode.OTHER -> ChatModeUi.OTHER
        }
}
