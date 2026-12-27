package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnStage
import java.util.concurrent.ConcurrentHashMap

/** Projects accumulator snapshots through their turn phases for publish and persist. */
internal class TurnMessageProjector(
    private val accumulatorManager: ChatGenerationAccumulatorManager,
    private val phasesByMessage: ConcurrentHashMap<MessageId, TurnPhase>,
) {
    fun projectAll(): AccumulatedMessages {
        val accumulated = accumulatorManager.toMessagesState()
        return AccumulatedMessages(
            messages =
                accumulated.messages.mapValues { (messageId, snapshot) ->
                    projectMessage(messageId, phasesByMessage[messageId], snapshot) ?: snapshot
                },
        )
    }

    fun projectMessage(
        messageId: MessageId,
        phase: TurnPhase?,
        snapshot: MessageSnapshot? = null,
    ): MessageSnapshot? {
        val base = snapshot ?: accumulatorManager.toMessagesState().messages[messageId] ?: return null
        return when (phase) {
            is TurnPhase.Active ->
                base.copy(
                    messageState = phase.stage.toMessageState(),
                    isComplete = false,
                    completedButNotSaved = false,
                    turnPhase = phase,
                )

            is TurnPhase.Terminal -> projectTerminal(base, phase.outcome)
            null -> base
        }
    }

    private fun projectTerminal(
        snapshot: MessageSnapshot,
        outcome: TurnOutcome,
    ): MessageSnapshot {
        val failed = outcome as? TurnOutcome.Failed
        val classifiedKind = (failed?.failureKind as? TurnFailureKind.Classified)?.kind
        return snapshot.copy(
            messageState = MessageState.COMPLETE,
            isComplete = true,
            turnPhase = TurnPhase.Terminal(outcome),
            completedButNotSaved = outcome is TurnOutcome.NotSaved,
            failureKind = classifiedKind ?: snapshot.failureKind.takeIf { failed == null },
            failureErrorCategory =
                classifiedKind?.let { ChatInferenceErrorClassifier.categoryForKind(it) }
                    ?: snapshot.failureErrorCategory.takeIf { failed == null },
            failureCorrelationId = failed?.correlationId ?: snapshot.failureCorrelationId.takeIf { failed == null },
        )
    }
}

private fun TurnStage.toMessageState(): MessageState =
    when (this) {
        TurnStage.LOADING -> MessageState.ENGINE_LOADING
        TurnStage.PROCESSING -> MessageState.PROCESSING
        TurnStage.THINKING -> MessageState.THINKING
        TurnStage.GENERATING -> MessageState.GENERATING
    }
