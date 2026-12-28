package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.Role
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
        private val messagePort: MessagePort?,
    ) {
        /** Shells without a port cannot prepare a follow-up; preparation yields None. */
        constructor(registry: TurnSessionRegistry) : this(registry, null)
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

        /** Bounded wait until [key]'s session leaves the registry, so its stash is visible. */
        open suspend fun awaitSessionRemoved(key: ActiveChatTurnKey) = registry.awaitRemoved(key)

        /**
         * Picks the first pending send-immediately handoff for [chatId] and
         * resolves its persisted plain message. Ready only while that message
         * is still the latest user message and no assistant message was
         * created after it; otherwise Stale (a later turn already consumed it
         * in history, so it must never start). None when nothing is pending.
         */
        open suspend fun prepareDegradedFollowUp(chatId: ChatId): DegradedFollowUpPrep {
            val handoff = pendingDegradedHandoffs(chatId).firstOrNull() ?: return DegradedFollowUpPrep.None
            val port = messagePort ?: return DegradedFollowUpPrep.None
            val persisted = port.getMessageById(handoff.userMessageId) ?: return DegradedFollowUpPrep.Stale(handoff)
            val createdAtMillis = persisted.createdAt ?: return DegradedFollowUpPrep.Stale(handoff)
            val messages = port.getMessagesForChat(chatId)
            val latestUser = messages.filter { message -> message.role == Role.USER }
                .maxByOrNull { message -> message.createdAt ?: Long.MIN_VALUE }
            val assistantAfter =
                messages.any { message ->
                    message.role == Role.ASSISTANT && (message.createdAt ?: Long.MIN_VALUE) > createdAtMillis
                }
            return if (latestUser?.id == handoff.userMessageId && !assistantAfter) {
                DegradedFollowUpPrep.Ready(handoff, createdAtMillis)
            } else {
                DegradedFollowUpPrep.Stale(handoff)
            }
        }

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

/** Outcome of preparing a degraded follow-up turn; see [SteerComposerUseCase.prepareDegradedFollowUp]. */
sealed interface DegradedFollowUpPrep {
    data class Ready(
        val handoff: DegradedSteerHandoff,
        val userMessageCreatedAtMillis: Long,
    ) : DegradedFollowUpPrep

    data class Stale(
        val handoff: DegradedSteerHandoff,
    ) : DegradedFollowUpPrep

    data object None : DegradedFollowUpPrep
}

private class InactiveSteerComposer : SteerComposerUseCase(TurnSessionRegistry()) {
    override fun pendingDegradedHandoffs(chatId: ChatId): List<DegradedSteerHandoff> = emptyList()

    override fun acknowledgeDegradedHandoff(
        chatId: ChatId,
        handoffId: SteerId,
    ): Boolean = false

    override suspend fun awaitSessionRemoved(key: ActiveChatTurnKey) = Unit

    override suspend fun prepareDegradedFollowUp(chatId: ChatId): DegradedFollowUpPrep = DegradedFollowUpPrep.None

    override fun observePending(chatId: ChatId): Flow<String?> = flowOf(null)

    override suspend fun retractPending(chatId: ChatId): String? = null

    override suspend fun dispatchDuringLiveTurn(
        chatId: ChatId,
        text: String,
        hasAttachments: Boolean,
    ): SteerDuringTurn? = null
}
