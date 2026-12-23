package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.inference.ModelType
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
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Pins the current event-mapping behavior of [CouncilPipelineInferenceEventMapper]
 * (which pipeline events surface downstream, the partial-chunk callback, and the
 * safety/error throws) ahead of its complexity refactor.
 */
@Tag("characterization")
class CouncilPipelineInferenceEventMapperCharacterizationTest {
    private val inferenceEventBus = InferenceEventBus()
    private val partialChunks = mutableListOf<String>()

    private fun handle(
        event: InferenceEvent,
        step: PipelineStep,
    ) {
        CouncilPipelineInferenceEventMapper.handlePipelineInferenceEvent(
            event = event,
            chatId = "chat-1",
            step = step,
            inferenceEventBus = inferenceEventBus,
            onPartialChunk = { chunk -> partialChunks.add(chunk) },
        )
    }

    @Test
    fun `thinking emits ThinkingLive with the step model type and no partial callback`() =
        runTest {
            val states = mutableListOf<MessageGenerationState>()
            val collectJob = launch { inferenceEventBus.openPipelineRequest("chat-1").toList(states) }
            runCurrent()

            handle(
                event = InferenceEvent.Thinking(chunk = "hmm", modelType = ModelType.MAIN),
                step = PipelineStep.SYNTHESIS,
            )
            advanceUntilIdle()
            collectJob.cancel()

            assertEquals(
                listOf(MessageGenerationState.ThinkingLive("hmm", ModelType.MAIN)),
                states,
            )
            assertTrue(partialChunks.isEmpty())
        }

    @Test
    fun `partial response fires the partial callback and emits GeneratingText`() =
        runTest {
            val states = mutableListOf<MessageGenerationState>()
            val collectJob = launch { inferenceEventBus.openPipelineRequest("chat-1").toList(states) }
            runCurrent()

            handle(
                event = InferenceEvent.PartialResponse(chunk = "hello", modelType = ModelType.DRAFT_ONE),
                step = PipelineStep.DRAFT_ONE,
            )
            advanceUntilIdle()
            collectJob.cancel()

            assertEquals(listOf("hello"), partialChunks)
            assertEquals(
                listOf(MessageGenerationState.GeneratingText("hello", ModelType.DRAFT_ONE)),
                states,
            )
        }

    @Test
    fun `lifecycle and result events are ignored`() =
        runTest {
            val states = mutableListOf<MessageGenerationState>()
            val collectJob = launch { inferenceEventBus.openPipelineRequest("chat-1").toList(states) }
            runCurrent()

            handle(
                event = InferenceEvent.EngineLoading(modelType = ModelType.MAIN),
                step = PipelineStep.SYNTHESIS,
            )
            handle(
                event = InferenceEvent.Finished(modelType = ModelType.MAIN),
                step = PipelineStep.SYNTHESIS,
            )
            advanceUntilIdle()
            collectJob.cancel()

            assertTrue(states.isEmpty(), "expected no states but was $states")
            assertTrue(partialChunks.isEmpty())
        }

    @Test
    fun `safety blocked emits Blocked then throws CancellationException`() =
        runTest {
            val states = mutableListOf<MessageGenerationState>()
            val collectJob = launch { inferenceEventBus.openPipelineRequest("chat-1").toList(states) }
            runCurrent()

            var thrown: Throwable? = null
            try {
                handle(
                    event = InferenceEvent.SafetyBlocked(reason = "policy", modelType = ModelType.FINAL_SYNTHESIS),
                    step = PipelineStep.FINAL,
                )
            } catch (e: CancellationException) {
                thrown = e
            }
            advanceUntilIdle()
            collectJob.cancel()

            assertEquals("Content blocked: policy", thrown?.message)
            assertEquals(
                listOf(MessageGenerationState.Blocked("policy", ModelType.FINAL_SYNTHESIS)),
                states,
            )
        }

    @Test
    fun `error event rethrows the original cause`() =
        runTest {
            val states = mutableListOf<MessageGenerationState>()
            val collectJob = launch { inferenceEventBus.openPipelineRequest("chat-1").toList(states) }
            runCurrent()

            val cause = RuntimeException("boom")
            var thrown: Throwable? = null
            try {
                handle(
                    event = InferenceEvent.Error(cause = cause, modelType = ModelType.MAIN),
                    step = PipelineStep.SYNTHESIS,
                )
            } catch (e: RuntimeException) {
                thrown = e
            }
            advanceUntilIdle()
            collectJob.cancel()

            assertSame(cause, thrown)
            assertTrue(states.isEmpty(), "expected no states but was $states")
        }
}
