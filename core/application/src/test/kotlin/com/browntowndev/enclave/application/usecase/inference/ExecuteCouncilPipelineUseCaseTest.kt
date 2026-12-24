package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeInferenceFactory
import com.browntowndev.enclave.core.testing.FakePipelineStatePort
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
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

            val result = useCase(chatId = "chat-1", initialState = initialState, persistenceSession = null)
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
                useCase(chatId = "chat-1", initialState = initialState, persistenceSession = null)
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
                persistenceSession = null,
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
}
