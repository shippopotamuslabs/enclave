package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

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

        open fun observePending(chatId: ChatId): Flow<String?> = registry.observePendingText(chatId)

        /** Retracts the live pending steer. The verbatim comes back only when the retract lands. */
        open suspend fun retractPending(chatId: ChatId): String? {
            val session = registry.steerSessionFor(chatId) ?: return null
            val pending = session.pendingSteer() ?: return null
            val phase = session.retractSteer(pending.id)
            return pending.verbatim.takeIf { phase == SteerPhase.RETRACTED }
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
