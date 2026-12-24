package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.Mode

/**
 * Maps between presentation [ChatModeUi] and domain [Mode].
 *
 * ENC-654: the domain collapsed FAST/THINKING into [Mode.DEFAULT]. The UI
 * enum keeps its entries until the picker redesign (ENC-649); both slot
 * chips dispatch as DEFAULT, and a persisted DEFAULT shows the Fast chip.
 */
object ChatModeMapper {
    fun ChatModeUi.toDomain(): Mode =
        when (this) {
            ChatModeUi.FAST -> Mode.DEFAULT
            ChatModeUi.THINKING -> Mode.DEFAULT
            ChatModeUi.COUNCIL -> Mode.COUNCIL
            ChatModeUi.OTHER -> Mode.OTHER
        }

    fun Mode.toUi(): ChatModeUi =
        when (this) {
            Mode.DEFAULT -> ChatModeUi.FAST
            Mode.COUNCIL -> ChatModeUi.COUNCIL
            Mode.OTHER -> ChatModeUi.OTHER
        }
}
