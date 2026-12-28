package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import javax.inject.Inject

/** Composer-facing steer slot. A missing live session means the send is a normal turn. */
open class SteerComposerUseCase
    @Inject
    constructor(
        private val registry: TurnSessionRegistry,
    ) {
        open suspend fun dispatchDuringLiveTurn(
            chatId: ChatId,
            text: String,
            hasAttachments: Boolean,
        ): SteerDuringTurn? {
            val session = registry.liveSession(chatId) ?: return null
            if (hasAttachments || text.isBlank()) return SteerDuringTurn.KeptDraft
            return when (session.submitSteer(text)) {
                is SteerSubmitResult.Accepted -> SteerDuringTurn.Submitted
                SteerSubmitResult.RejectedNotActive -> null
                else -> SteerDuringTurn.KeptDraft
            }
        }

        companion object {
            fun inactive(): SteerComposerUseCase = InactiveSteerComposer()
        }
    }

enum class SteerDuringTurn { Submitted, KeptDraft }

private class InactiveSteerComposer : SteerComposerUseCase(TurnSessionRegistry()) {
    override suspend fun dispatchDuringLiveTurn(
        chatId: ChatId,
        text: String,
        hasAttachments: Boolean,
    ): SteerDuringTurn? = null
}
