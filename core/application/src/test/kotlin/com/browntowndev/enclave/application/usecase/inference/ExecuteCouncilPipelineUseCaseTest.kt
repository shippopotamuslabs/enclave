package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeInferenceFactory
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakePipelineStatePort
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineState
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExecuteCouncilPipelineUseCaseTest {
    private val inferenceFactory = FakeInferenceFactory()
    private val activeModelProvider = FakeActiveModelProvider()
    private val inferenceEventBus = InferenceEventBus()
    private val pipelineStatePort = FakePipelineStatePort()

    private val useCase =
        ExecuteCouncilPipelineUseCase(
            inferenceFactory = inferenceFactory,
            activeModelProvider = activeModelProvider,
            inferenceEventBus = inferenceEventBus,
            recordPipelineStateUseCase = RecordPipelineStateUseCase(pipelineStatePort),
            clearPipelineStateUseCase = ClearPipelineStateUseCase(pipelineStatePort),
        )

    private val initialState =
        PipelineState(
            chatId = "chat-1",
            currentStep = PipelineStep.DRAFT_ONE,
            userMessage = "hello",
            startTimeMs = 0L,
        )

    @Test
    fun `missing model configuration emits Failed, clears persisted state, and returns current state`() =
        runTest {
            val failure = InferenceModelNotConfiguredException("No default assignment for FAST")
            inferenceFactory.invocationFailure = failure
            pipelineStatePort.persistedStates["chat-1"] = initialState

            val states = mutableListOf<MessageGenerationState>()
            val collectJob = launch { inferenceEventBus.openPipelineRequest("chat-1").toList(states) }
            runCurrent()

            val result = useCase(chatId = "chat-1", initialState = initialState, turnSession = null)
            advanceUntilIdle()
            collectJob.cancel()

            assertEquals(initialState, result)
            assertTrue(states.any { it is MessageGenerationState.Processing }, "expected Processing in $states")
            val failed = states.filterIsInstance<MessageGenerationState.Failed>().single()
            assertSame(failure, failed.error)
            assertEquals(listOf("chat-1"), pipelineStatePort.clearCalls)
            assertTrue(pipelineStatePort.persistedStates.isEmpty())
            assertTrue(pipelineStatePort.persistCalls.isEmpty())
        }

    @Test
    fun `cancellation from a step propagates instead of emitting Failed`() =
        runTest {
            inferenceFactory.invocationFailure = CancellationException("cancelled")

            val states = mutableListOf<MessageGenerationState>()
            val collectJob = launch { inferenceEventBus.openPipelineRequest("chat-1").toList(states) }
            runCurrent()

            var thrown: Throwable? = null
            try {
                useCase(chatId = "chat-1", initialState = initialState, turnSession = null)
            } catch (e: CancellationException) {
                thrown = e
            }
            advanceUntilIdle()
            collectJob.cancel()

            assertTrue(thrown is CancellationException, "expected CancellationException but was $thrown")
            assertTrue(states.none { it is MessageGenerationState.Failed }, "no Failed expected in $states")
            assertTrue(pipelineStatePort.clearCalls.isEmpty())
        }

    @Test
    fun `seat override wins for its step and other steps use slot assignments`() =
        runTest {
            val seatOverride =
                ChatModelOverride.Local(
                    configId = LocalModelConfigurationId("seat-local-1"),
                    displayName = "Seat Local Model",
                )

            val states = mutableListOf<MessageGenerationState>()
            val collectJob = launch { inferenceEventBus.openPipelineRequest("chat-1").toList(states) }
            runCurrent()

            useCase(
                chatId = "chat-1",
                initialState = initialState,
                turnSession = null,
                seatOverrides = mapOf(ModelType.DRAFT_ONE to seatOverride),
            )
            advanceUntilIdle()
            collectJob.cancel()

            assertEquals(listOf(LocalModelConfigurationId("seat-local-1")), inferenceFactory.invokedLocalConfigIds)
            assertTrue(
                ModelType.DRAFT_ONE !in inferenceFactory.invokedModelTypes,
                "draft-one slot must be bypassed, was ${inferenceFactory.invokedModelTypes}",
            )
            assertTrue(ModelType.DRAFT_TWO in inferenceFactory.invokedModelTypes)
            assertTrue(ModelType.MAIN in inferenceFactory.invokedModelTypes)
            assertTrue(ModelType.FINAL_SYNTHESIS in inferenceFactory.invokedModelTypes)
            assertTrue(seatOverride in activeModelProvider.requestedOverrides)
            val draftCompleted =
                states.filterIsInstance<MessageGenerationState.StepCompleted>()
                    .single { it.stepType == PipelineStep.DRAFT_ONE }
            assertEquals("Seat Local Model", draftCompleted.modelDisplayName)
        }

    @Test
    fun `council session settles each step message while siblings stay active`() =
        runTest {
            val chatPort = FakeChatPort()
            val messageIds =
                mapOf(
                    ModelType.DRAFT_ONE to MessageId("assistant-draft-one"),
                    ModelType.DRAFT_TWO to MessageId("assistant-draft-two"),
                    ModelType.MAIN to MessageId("assistant-main"),
                    ModelType.FINAL_SYNTHESIS to MessageId("assistant-final"),
                )
            chatPort.assistantMessageIdsByModelType.putAll(messageIds)
            val factory =
                TurnSessionFactory(
                    chatPort = chatPort,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    clock = SystemClock(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    messagePort = FakeMessagePort(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                )
            val session =
                factory.start(
                    mode = Mode.COUNCIL,
                    key = ActiveChatTurnKey(ChatId("chat-1"), messageIds.getValue(ModelType.DRAFT_ONE)),
                    userMessageId = MessageId("user-1"),
                    primaryModelType = ModelType.DRAFT_ONE,
                )
            inferenceFactory.llm.eventsToEmit =
                listOf(
                    InferenceEvent.Thinking(chunk = "step-thinking", modelType = ModelType.DEFAULT),
                    InferenceEvent.PartialResponse(chunk = "step-out-", modelType = ModelType.DEFAULT),
                    InferenceEvent.PartialResponse(chunk = "text", modelType = ModelType.DEFAULT),
                    InferenceEvent.Finished(modelType = ModelType.DEFAULT),
                )
            val phasesAtStepEntry = mutableMapOf<ModelType, Map<MessageId, TurnPhase>>()
            inferenceFactory.onEntered = {
                phasesAtStepEntry[inferenceFactory.invokedModelTypes.last()] = session.phasesSnapshot()
            }
            session.start()
            session.execute {
                useCase(chatId = "chat-1", initialState = initialState, turnSession = session)
            }

            // At DRAFT_TWO entry the first step message is already
            // Terminal(Finished) while its sibling is still Active.
            val atDraftTwo = phasesAtStepEntry.getValue(ModelType.DRAFT_TWO)
            assertEquals(
                TurnPhase.Terminal(TurnOutcome.Finished),
                atDraftTwo[messageIds.getValue(ModelType.DRAFT_ONE)],
            )
            assertTrue(atDraftTwo[messageIds.getValue(ModelType.DRAFT_TWO)] is TurnPhase.Active)

            // Every step message settles Finished and persists on its own.
            messageIds.values.forEach { messageId ->
                assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), session.phaseFor(messageId))
            }
            assertEquals(4, chatPort.persistTurnMessagesCalls.size)
            assertTrue(chatPort.persistTurnMessagesCalls.all { it.size == 1 })
            assertEquals(
                messageIds.values.toSet(),
                chatPort.persistTurnMessagesCalls.flatten().map { it.messageId }.toSet(),
            )
            // Persisted content per step equals the fake streamed output:
            // chunks reach the session accumulator, not only the bus.
            val persistedByMessageId =
                chatPort.persistTurnMessagesCalls.flatten().associateBy { it.messageId }
            messageIds.values.forEach { messageId ->
                val persisted = persistedByMessageId.getValue(messageId)
                assertEquals("step-out-text", persisted.content, "content for $messageId")
                assertEquals("step-thinking", persisted.thinkingRaw, "thinking for $messageId")
                assertTrue(persisted.isComplete)
            }
        }
}
