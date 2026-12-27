package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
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
 * (which pipeline events surface downstream, the forwarded-state callback, and the
 * safety/error throws) ahead of its complexity refactor.
 */
@Tag("characterization")
class CouncilPipelineInferenceEventMapperCharacterizationTest {
    private val inferenceEventBus = InferenceEventBus()
    private val forwardedStates = mutableListOf<MessageGenerationState>()

    private suspend fun handle(
        event: InferenceEvent,
        step: PipelineStep,
    ) {
        CouncilPipelineInferenceEventMapper.handlePipelineInferenceEvent(
            event = event,
            chatId = "chat-1",
            step = step,
            inferenceEventBus = inferenceEventBus,
            onState = { state -> forwardedStates.add(state) },
        )
    }

    @Test
    fun `thinking emits ThinkingLive with the step model type and forwards it`() =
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
            assertEquals(states, forwardedStates)
        }

    @Test
    fun `partial response emits and forwards GeneratingText`() =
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

            assertEquals(
                listOf(MessageGenerationState.GeneratingText("hello", ModelType.DRAFT_ONE)),
                states,
            )
            assertEquals(states, forwardedStates)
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
            assertTrue(forwardedStates.isEmpty())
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
            assertEquals(states, forwardedStates)
        }

    @Test
    fun `tool batch events emit step states for the step message`() =
        runTest {
            val calls = listOf(AgentToolCall("c1", "web_search", """{"query":"cats"}"""))

            handle(
                event = InferenceEvent.ToolCallsStarted(calls = calls, modelType = ModelType.MAIN),
                step = PipelineStep.SYNTHESIS,
            )
            handle(
                event =
                    InferenceEvent.ToolCallFinished(
                        callId = "c1",
                        toolName = "web_search",
                        resultJson = """{"results":[]}""",
                        softFailure = false,
                        truncated = false,
                        durationMs = 9L,
                        modelType = ModelType.MAIN,
                    ),
                step = PipelineStep.SYNTHESIS,
            )

            assertEquals(
                listOf(
                    MessageGenerationState.ToolCallsStarted(calls, ModelType.MAIN),
                    MessageGenerationState.ToolCallFinished(
                        callId = "c1",
                        toolName = "web_search",
                        resultJson = """{"results":[]}""",
                        softFailure = false,
                        truncated = false,
                        durationMs = 9L,
                        modelType = ModelType.MAIN,
                    ),
                ),
                forwardedStates,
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
