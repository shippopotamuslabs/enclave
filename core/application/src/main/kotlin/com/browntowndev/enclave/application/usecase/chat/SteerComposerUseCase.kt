package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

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

        /** Settled degraded handoffs for [chatId] that must send immediately, in settle order. */
        open fun pendingDegradedHandoffs(chatId: ChatId): List<DegradedSteerHandoff> =
            registry.pendingDegradedHandoffs(chatId).filter { handoff -> handoff.sendImmediately }

        /** Clears one settled handoff after its follow-up turn starts. */
        open fun acknowledgeDegradedHandoff(
            chatId: ChatId,
            handoffId: SteerId,
        ): Boolean = registry.acknowledgeDegradedHandoff(chatId, handoffId)

        /** Retracts the live pending steer. The verbatim comes back only when the retract lands. */
        open suspend fun retractPending(chatId: ChatId): String? {
            val session = registry.steerSessionFor(chatId) ?: return null
            return session.retractPendingSteer()
        }

        companion object {
            fun inactive(): SteerComposerUseCase = InactiveSteerComposer()
        }
    }

enum class SteerDuringTurn { Submitted, KeptDraft }

private class InactiveSteerComposer : SteerComposerUseCase(TurnSessionRegistry()) {
    override fun pendingDegradedHandoffs(chatId: ChatId): List<DegradedSteerHandoff> = emptyList()

    override fun acknowledgeDegradedHandoff(
        chatId: ChatId,
        handoffId: SteerId,
    ): Boolean = false

    override fun observePending(chatId: ChatId): Flow<String?> = flowOf(null)

    override suspend fun retractPending(chatId: ChatId): String? = null

    override suspend fun dispatchDuringLiveTurn(
        chatId: ChatId,
        text: String,
        hasAttachments: Boolean,
    ): SteerDuringTurn? = null
}
