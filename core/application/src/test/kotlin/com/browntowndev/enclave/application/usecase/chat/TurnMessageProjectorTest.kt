package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentHashMap

class TurnMessageProjectorTest {
    private val assistantId = MessageId("assistant")

    @Test
    fun `active phase stamps turnPhase and matching messageState for every stage`() =
        runTest {
            val projector = projectorWithLiveSnapshot()

            TurnStage.entries.forEach { stage ->
                val phase = TurnPhase.Active(stage)
                val projected = projector.projectMessage(assistantId, phase)
                assertEquals(phase, projected?.turnPhase, "stage=$stage")
                assertEquals(stage.toExpectedMessageState(), projected?.messageState, "stage=$stage")
                assertFalse(projected?.isComplete == true, "stage=$stage")
            }
        }

    @Test
    fun `terminal failed stamps classified kind category and correlation`() =
        runTest {
            val projector = projectorWithLiveSnapshot()
            val outcome =
                TurnOutcome.Failed(
                    failureKind = TurnFailureKind.Classified(ChatInferenceFailureKind.BUSY),
                    correlationId = "corr-1",
                )

            val projected = projector.projectMessage(assistantId, TurnPhase.Terminal(outcome))

            assertEquals(TurnPhase.Terminal(outcome), projected?.turnPhase)
            assertEquals(MessageState.FAILED, projected?.messageState)
            assertEquals("BUSY", projected?.failureKindCode)
            assertTrue(projected?.isComplete == true)
            assertEquals(ChatInferenceFailureKind.BUSY, projected?.failureKind)
            assertEquals(ChatInferenceErrorCategory.BUSY, projected?.failureErrorCategory)
            assertEquals("corr-1", projected?.failureCorrelationId)
            assertFalse(projected?.completedButNotSaved == true)
        }

    @Test
    fun `terminal stream-ended failure projects visible transport kind`() =
        runTest {
            // ENC-1305: a stream-end settle must carry a visible failure kind;
            // a null kind drops the failure notice downstream and the turn
            // renders as a silent finish.
            val projector = projectorWithLiveSnapshot()
            val outcome = TurnOutcome.Failed(TurnFailureKind.StreamEndedWithoutTerminal)

            val projected = projector.projectMessage(assistantId, TurnPhase.Terminal(outcome))

            assertEquals(TurnPhase.Terminal(outcome), projected?.turnPhase)
            assertEquals(MessageState.FAILED, projected?.messageState)
            assertEquals("TRANSPORT_FAILURE", projected?.failureKindCode)
            assertEquals(ChatInferenceFailureKind.TRANSPORT_FAILURE, projected?.failureKind)
            assertEquals(ChatInferenceErrorCategory.TRANSPORT_FAILURE, projected?.failureErrorCategory)
        }

    @Test
    fun `terminal cancelled stamps CANCELLED without failure code`() =
        runTest {
            val projector = projectorWithLiveSnapshot()

            val projected =
                projector.projectMessage(assistantId, TurnPhase.Terminal(TurnOutcome.Cancelled))

            assertEquals(MessageState.CANCELLED, projected?.messageState)
            assertNull(projected?.failureKindCode)
            assertTrue(projected?.isComplete == true)
        }

    @Test
    fun `terminal interrupted stamps FAILED with interrupted code - never complete`() =
        runTest {
            val projector = projectorWithLiveSnapshot()

            val projected =
                projector.projectMessage(assistantId, TurnPhase.Terminal(TurnOutcome.Interrupted))

            assertEquals(MessageState.FAILED, projected?.messageState)
            assertEquals("INTERRUPTED", projected?.failureKindCode)
        }

    @Test
    fun `terminal not saved sets completedButNotSaved`() =
        runTest {
            val projector = projectorWithLiveSnapshot()

            val projected =
                projector.projectMessage(assistantId, TurnPhase.Terminal(TurnOutcome.NotSaved))

            assertEquals(TurnPhase.Terminal(TurnOutcome.NotSaved), projected?.turnPhase)
            assertEquals(MessageState.COMPLETE, projected?.messageState)
            assertTrue(projected?.completedButNotSaved == true)
        }

    @Test
    fun `terminal finished stamps complete`() =
        runTest {
            val projector = projectorWithLiveSnapshot()

            val projected =
                projector.projectMessage(assistantId, TurnPhase.Terminal(TurnOutcome.Finished))

            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), projected?.turnPhase)
            assertEquals(MessageState.COMPLETE, projected?.messageState)
            assertTrue(projected?.isComplete == true)
        }

    @Test
    fun `null phase returns the base snapshot unchanged`() =
        runTest {
            val manager = liveManager()
            val base = manager.toMessagesState().messages.getValue(assistantId)
            val projector = TurnMessageProjector(manager, ConcurrentHashMap())

            val projected = projector.projectMessage(assistantId, null)

            assertEquals(base, projected)
            assertNull(projected?.turnPhase)
        }

    private suspend fun projectorWithLiveSnapshot(): TurnMessageProjector =
        TurnMessageProjector(liveManager(), ConcurrentHashMap())

    private suspend fun liveManager(): ChatGenerationAccumulatorManager {
        val manager =
            ChatGenerationAccumulatorManager(
                mode = Mode.DEFAULT,
                chatId = ChatId("chat"),
                userMessageId = MessageId("user"),
                defaultAssistantMessageId = assistantId,
                chatRepository = FakeChatPort(),
                clock = SystemClock(),
            )
        manager.reduce(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
        return manager
    }

    private fun TurnStage.toExpectedMessageState(): MessageState =
        when (this) {
            TurnStage.LOADING -> MessageState.ENGINE_LOADING
            TurnStage.PROCESSING -> MessageState.PROCESSING
            TurnStage.THINKING -> MessageState.THINKING
            TurnStage.GENERATING -> MessageState.GENERATING
        }
}
