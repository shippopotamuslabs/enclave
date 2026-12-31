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

/**
 * Composer-facing steer queue (ENC-1355). A missing live session means the send is a normal turn.
 *
 * The inactive instance ([inactive]) holds no registry at all: every operation
 * is a no-op in place, so shells without a live-turn graph never construct a
 * decoy [TurnSessionRegistry] just to talk to an empty one.
 */
// ENC-1355 (TooManyFunctions): Cohesive composer steer surface; observeQueue, retractSteer, updateSteerText, updateSteerTextAndRelease, and setSteerHeld are the by-id queue operations.; grouping rejected: splitting would scatter the composer-facing steer API.
@Suppress("TooManyFunctions")
open class SteerComposerUseCase
    @Inject
    constructor(
        private val registry: TurnSessionRegistry?,
        private val messagePort: MessagePort?,
    ) {
        /** Shells without a port cannot prepare a follow-up; preparation yields None. */
        constructor(registry: TurnSessionRegistry) : this(registry, null)

        private constructor() : this(null, null)

        open suspend fun dispatchDuringLiveTurn(
            chatId: ChatId,
            text: String,
            hasAttachments: Boolean,
        ): SteerDuringTurn? {
            val session = registry?.liveSession(chatId) ?: return null
            if (hasAttachments || text.isBlank()) return SteerDuringTurn.KeptDraft
            return when (session.submitSteer(text)) {
                is SteerSubmitResult.Accepted -> SteerDuringTurn.Submitted
                SteerSubmitResult.RejectedNotActive -> null
                SteerSubmitResult.RejectedBlank -> SteerDuringTurn.KeptDraft
            }
        }

        /** Pending queue for [chatId] in FIFO order, held flags included (ENC-1355). */
        open fun observeQueue(chatId: ChatId): Flow<List<QueuedSteer>> =
            registry?.observeQueue(chatId) ?: flowOf(emptyList())

        /** Retracts one queued steer by id. The verbatim comes back only when the retract lands. */
        open suspend fun retractSteer(
            chatId: ChatId,
            steerId: SteerId,
        ): String? {
            val session = registry?.steerSessionFor(chatId) ?: return null
            return session.retractQueuedSteer(steerId)
        }

        /** Rewrites one pending steer's verbatim. Held steers stay editable; consumed rows refuse. */
        open suspend fun updateSteerText(
            chatId: ChatId,
            steerId: SteerId,
            text: String,
        ): Boolean {
            val session = registry?.steerSessionFor(chatId) ?: return false
            return session.updateSteerVerbatim(steerId, text)
        }

        /** Rewrites one pending steer's verbatim and releases its hold in one call (ENC-1355 edit-save). */
        open suspend fun updateSteerTextAndRelease(
            chatId: ChatId,
            steerId: SteerId,
            text: String,
        ): Boolean {
            val session = registry?.steerSessionFor(chatId) ?: return false
            return session.saveSteerVerbatim(steerId, text)
        }

        /** Holds one queued steer from delivery while it is edited, or releases it back. */
        open suspend fun setSteerHeld(
            chatId: ChatId,
            steerId: SteerId,
            held: Boolean,
        ): Boolean {
            val session = registry?.steerSessionFor(chatId) ?: return false
            return if (held) session.holdSteer(steerId) else session.releaseSteer(steerId)
        }

        /** Settled degraded handoffs for [chatId] that must send immediately, in settle order. */
        open fun pendingDegradedHandoffs(chatId: ChatId): List<DegradedSteerHandoff> =
            registry?.pendingDegradedHandoffs(chatId)?.filter { handoff -> handoff.sendImmediately }.orEmpty()

        /** Clears one settled handoff after its follow-up turn starts. */
        open fun acknowledgeDegradedHandoff(
            chatId: ChatId,
            handoffId: SteerId,
        ): Boolean = registry?.acknowledgeDegradedHandoff(chatId, handoffId) ?: false

        /** Bounded wait until [key]'s session leaves the registry, so its stash is visible. */
        open suspend fun awaitSessionRemoved(key: ActiveChatTurnKey) {
            registry?.awaitRemoved(key)
        }

        /**
         * Picks the first pending send-immediately handoff for [chatId] and
         * resolves its persisted plain message. Ready only while that handoff
         * is also the last pending send-immediately handoff, its message is
         * still the latest user message, and no assistant message was created
         * after it. Non-last handoffs are Stale: the caller's drain loop acks
         * them into history and retries, so one follow-up turn starts from the
         * latest plain only. Any other non-Ready outcome is Stale too (a later
         * turn already consumed it in history, so it must never start). None
         * when nothing is pending.
         */
        open suspend fun prepareDegradedFollowUp(chatId: ChatId): DegradedFollowUpPrep {
            val pending = pendingDegradedHandoffs(chatId)
            val handoff = pending.firstOrNull() ?: return DegradedFollowUpPrep.None
            // ENC-1355 freshness batch: only the last pending plain may start
            // the follow-up turn; earlier plains settle as Stale history.
            if (handoff != pending.last()) return DegradedFollowUpPrep.Stale(handoff)
            val port = messagePort ?: return DegradedFollowUpPrep.None
            val createdAtMillis =
                port.getMessageById(handoff.userMessageId)?.createdAt ?: return DegradedFollowUpPrep.Stale(handoff)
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

        companion object {
            /** No-op composer with no registry behind it; see the class doc. */
            fun inactive(): SteerComposerUseCase = SteerComposerUseCase()
        }
    }

enum class SteerDuringTurn { Submitted, KeptDraft }

/**
 * Outcome of preparing a degraded follow-up turn (ENC-1355): Ready names the
 * last pending send-immediately handoff while it is still fresh, so a drained
 * batch starts exactly one follow-up turn. Stale names a handoff the caller
 * acks into history without starting a turn. See
 * [SteerComposerUseCase.prepareDegradedFollowUp].
 */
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
