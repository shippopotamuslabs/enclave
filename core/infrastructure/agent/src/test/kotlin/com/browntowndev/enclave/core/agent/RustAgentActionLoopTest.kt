// MockK justification: FfiAgentEngine/FfiSession are UniFFI-generated third-party types with no fake in :core:support:testing; mocking their surface is the only seam for RustAgentActionLoop (ENC-943).
@file:Suppress("ForbiddenMockKInTests")

package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.util.FakeToolStreamGatePort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionIoParams
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnLifecycleEvent
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Seam tests for [RustAgentActionLoop] gaps not covered by the disabled JVM
 * adapter test or the native contract tests: retry backoff, model-turn
 * failure submission, and tool-result submission failure (ENC-943).
 */
class RustAgentActionLoopTest {
    private val engine = mockk<FfiAgentEngine>(relaxed = true)
    private val session = mockk<FfiSession>(relaxed = true)
    private val actionLoop = RustAgentActionLoop(NoOpLogging, FakeToolStreamGatePort())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun callModelWithRetryAfterDelaysBeforeTurn() =
        runTest {
            var turnStartedAt = -1L
            every { engine.nextAction(session) } returnsMany
                listOf(
                    FfiAgentAction.CallModel(modelRequest(retryAfterMs = 5_000uL, modelRetryAttempt = 1u)),
                    FfiAgentAction.Finished,
                )
            val host = recordingHost(onTurn = { turnStartedAt = currentTime })

            val events = collectLoop(host)

            assertEquals(5_000L, turnStartedAt)
            assertEquals(AgentLoopEvent.Finished, events.last())
        }

    @Test
    fun callModelEnqueuesLifecycleEventBehindStreamedTokens() =
        runTest {
            every { engine.nextAction(session) } returnsMany
                listOf(
                    // allowToolCall=false: the fake gate emits each chunk during the
                    // turn instead of flushing the whole buffer at finish.
                    FfiAgentAction.CallModel(modelRequest(allowToolCall = false)),
                    FfiAgentAction.Finished,
                )
            val events = collectLoop(steerSliceHost())

            assertEquals(
                listOf(
                    AgentLoopEvent.TextToken("slice"),
                    AgentLoopEvent.ModelTurnLifecycle(
                        AgentModelTurnLifecycleEvent.AnswerStreamBoundary(ModelType.MAIN),
                    ),
                    AgentLoopEvent.TextToken("resumed"),
                ),
                events.filter { it is AgentLoopEvent.TextToken || it is AgentLoopEvent.ModelTurnLifecycle },
            )
            assertEquals(AgentLoopEvent.Finished, events.last())
        }

    // ENC-1239 F1: on a gated turn (allowToolCall=true) the fake gate holds
    // every chunk until finish. The lifecycle callback must flush the held
    // slice text before the boundary enqueues; without the flush the boundary
    // lands first and the held text arrives merged after it.
    @Test
    fun callModelGatedTurnFlushesHeldTextBeforeLifecycleEvent() =
        runTest {
            every { engine.nextAction(session) } returnsMany
                listOf(
                    FfiAgentAction.CallModel(modelRequest()),
                    FfiAgentAction.Finished,
                )

            val events = collectLoop(steerSliceHost())

            assertEquals(
                listOf(
                    AgentLoopEvent.TextToken("slice"),
                    AgentLoopEvent.ModelTurnLifecycle(
                        AgentModelTurnLifecycleEvent.AnswerStreamBoundary(ModelType.MAIN),
                    ),
                    AgentLoopEvent.TextToken("resumed"),
                ),
                events.filter { it is AgentLoopEvent.TextToken || it is AgentLoopEvent.ModelTurnLifecycle },
            )
            assertEquals(AgentLoopEvent.Finished, events.last())
        }

    private fun steerSliceHost(): AgentLoopHostCallbacks =
        object : AgentLoopHostCallbacks {
            override suspend fun completeModelTurn(
                sessionMessages: List<AgentLoopMessage>,
                systemPrompt: String,
                activeToolNames: List<String>,
                allowToolCall: Boolean,
                contextReferenceIds: List<String>,
                cacheHints: List<String>,
                transcriptRevision: Long,
                onTextToken: suspend (String) -> Unit,
                onThinkingToken: suspend (String) -> Unit,
                onLifecycleEvent: suspend (AgentModelTurnLifecycleEvent) -> Unit,
            ): AgentModelTurnResult {
                onTextToken("slice")
                onLifecycleEvent(
                    AgentModelTurnLifecycleEvent.AnswerStreamBoundary(ModelType.MAIN),
                )
                onTextToken("resumed")
                return AgentModelTurnResult(
                    assistantText = "slice resumed",
                    toolCalls = emptyList(),
                    finishReason = AgentFinishReason.Stop,
                )
            }

            override suspend fun executeTools(calls: List<AgentToolCall>): List<AgentToolResult> = emptyList()
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun rateLimitedTurnReportsServerCodeAndDelaysRetryByServerRetryAfter() =
        runTest {
            var turnStartedAt = -1L
            var turns = 0
            every { engine.nextAction(session) } returnsMany
                listOf(
                    FfiAgentAction.CallModel(modelRequest()),
                    FfiAgentAction.CallModel(modelRequest(retryAfterMs = 30_000uL, modelRetryAttempt = 1u)),
                    FfiAgentAction.Finished,
                )
            val reportSlot = slot<FfiModelTurnFailureReport>()
            every { engine.submitModelTurnFailure(session, capture(reportSlot)) } answers { }
            val host =
                recordingHost(
                    onTurn = {
                        turns += 1
                        if (turns == 1) throw ProvidedInferenceException.RateLimited(retryAfterMs = 30_000L)
                        turnStartedAt = currentTime
                    },
                )

            val events = collectLoop(host)

            assertEquals(30_000L, turnStartedAt)
            assertEquals(FfiModelApiErrorClass.TRANSIENT, reportSlot.captured.errorClass)
            assertEquals(429.toUShort(), reportSlot.captured.httpStatus)
            assertEquals("rate_limited", reportSlot.captured.providerCode)
            assertEquals(30_000uL, reportSlot.captured.retryAfterMs)
            assertEquals(AgentLoopEvent.Finished, events.last())
        }

    @Test
    fun rateLimitedTerminalDetailNamesRateLimitedNotKeyNotProvisioned() =
        runTest {
            val reportSlot = slot<FfiModelTurnFailureReport>()
            every { engine.submitModelTurnFailure(session, capture(reportSlot)) } answers { }
            var actions = 0
            every { engine.nextAction(session) } answers {
                actions += 1
                if (actions == 1) {
                    FfiAgentAction.CallModel(modelRequest())
                } else {
                    FfiAgentAction.Failed(
                        AgentException.GuardrailExceeded(
                            kind = "model_api_retries_exhausted",
                            detail = reportSlot.captured.message,
                        ),
                    )
                }
            }
            val host =
                recordingHost(
                    onTurn = { throw ProvidedInferenceException.RateLimited(retryAfterMs = 30_000L) },
                )

            val events = collectLoop(host)

            val failed = events.last() as AgentLoopEvent.Failed
            assertEquals(ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED, failed.failureKind)
            assertTrue(failed.message.contains("rate_limited"), failed.message)
            assertFalse(failed.message.contains("key_not_provisioned"), failed.message)
            val cause = (failed.cause as AgentFailureException).cause
            assertTrue(cause is ProvidedInferenceException.RateLimited, "$cause")
            assertEquals(429, (cause as ProvidedInferenceException).httpStatus)
            assertEquals(30_000L, cause.retryAfterMs)
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun cancelDuringBackoffSettlesWithoutWaitingForTheDelay() =
        runTest {
            var turns = 0
            every { engine.nextAction(session) } returnsMany
                listOf(
                    FfiAgentAction.CallModel(modelRequest(retryAfterMs = 30_000uL, modelRetryAttempt = 1u)),
                    FfiAgentAction.Finished,
                )
            val host = recordingHost(onTurn = { turns += 1 })

            val job =
                backgroundScope.launch {
                    runCatching { collectLoop(host) }
                }
            runCurrent()
            assertEquals(0, turns)

            job.cancel()
            job.join()

            assertEquals(0, turns)
            assertTrue(currentTime < 30_000L, "settled at virtual ${currentTime}ms")
        }

    @Test
    fun modelTurnFailureSubmitsClassifiedReportAndContinues() =
        runTest {
            var turns = 0
            every { engine.nextAction(session) } returnsMany
                listOf(
                    FfiAgentAction.CallModel(modelRequest()),
                    FfiAgentAction.CallModel(modelRequest()),
                    FfiAgentAction.Finished,
                )
            val reportSlot = slot<FfiModelTurnFailureReport>()
            every { engine.submitModelTurnFailure(session, capture(reportSlot)) } answers { }
            val host =
                recordingHost(
                    onTurn = {
                        turns += 1
                        if (turns == 1) throw IllegalStateException("provider exploded")
                    },
                )

            val events = collectLoop(host)

            assertEquals(2, turns)
            assertTrue(reportSlot.captured.message.contains("provider exploded"), reportSlot.captured.message)
            assertEquals(AgentLoopEvent.Finished, events.last())
        }

    @Test
    fun toolSubmitFailureEmitsFailedAndStopsLoop() =
        runTest {
            every { engine.nextAction(session) } returns FfiAgentAction.ExecuteTools(
                listOf(FfiToolCallRecord(callId = "c1", name = "web_search", argumentsJson = "{}", repairMetadata = null)),
            )
            every { engine.submitToolResults(session, any()) } throws AgentException.RepairFailed("web_search", "boom")
            val host =
                recordingHost(
                    onTools = { calls ->
                        calls.map { call ->
                            AgentToolResult(callId = call.callId, resultJson = "{}", truncated = false, softFailure = false)
                        }
                    },
                )

            val events = collectLoop(host)

            assertEquals(1, events.filterIsInstance<AgentLoopEvent.ToolCallsStarted>().size)
            assertEquals(1, events.filterIsInstance<AgentLoopEvent.ToolCallFinished>().size)
            val failed = events.last() as AgentLoopEvent.Failed
            assertTrue(failed.message.contains("Failed to submit tool results"), failed.message)
            verify(exactly = 1) { engine.nextAction(session) }
        }

    @Test
    fun toolExecutionFailureEmitsStartedWithoutFinished() =
        runTest {
            every { engine.nextAction(session) } returns FfiAgentAction.ExecuteTools(
                listOf(FfiToolCallRecord(callId = "c1", name = "web_search", argumentsJson = "{}", repairMetadata = null)),
            )
            val host =
                recordingHost(onTools = { throw IllegalStateException("executor exploded") })

            val events = mutableListOf<AgentLoopEvent>()
            val result =
                runCatching {
                    kotlinx.coroutines.flow.channelFlow {
                        with(actionLoop) { runActionLoop(engine, session, host, config()) }
                    }.collect { events += it }
                }

            assertEquals(1, events.filterIsInstance<AgentLoopEvent.ToolCallsStarted>().size)
            assertEquals(0, events.filterIsInstance<AgentLoopEvent.ToolCallFinished>().size)
            val error = result.exceptionOrNull()
            assertTrue(error is IllegalStateException, "expected IllegalStateException, got $error")
            assertTrue(error?.message.orEmpty().contains("executor exploded"), error?.message.orEmpty())
        }

    private suspend fun collectLoop(host: AgentLoopHostCallbacks): List<AgentLoopEvent> =
        kotlinx.coroutines.flow.channelFlow {
            with(actionLoop) { runActionLoop(engine, session, host, config()) }
        }.toList()

    private fun modelRequest(
        retryAfterMs: ULong? = null,
        modelRetryAttempt: UInt? = null,
        allowToolCall: Boolean = true,
    ): FfiModelRequest =
        FfiModelRequest(
            sessionMessages = emptyList(),
            systemPrompt = "system",
            activeTools = emptyList(),
            allowToolCall = allowToolCall,
            contextReferenceIds = emptyList(),
            cacheHints = emptyList(),
            providerContext =
                FfiProviderContextSnapshot(
                    transcriptRevision = 0uL,
                    sidecarGeneration = 0u,
                    sidecarByteLen = 0u,
                    compactionPassesThisTurn = 0u,
                    destructiveTiersThisTurn = 0u,
                    pressureRatioAtCallModelMillis = 0u,
                ),
            retryAfterMs = retryAfterMs,
            modelRetryAttempt = modelRetryAttempt,
        )

    private fun recordingHost(
        onTurn: () -> Unit = {},
        onTools: suspend (List<AgentToolCall>) -> List<AgentToolResult> = { emptyList() },
    ): AgentLoopHostCallbacks =
        object : AgentLoopHostCallbacks {
            override suspend fun completeModelTurn(
                sessionMessages: List<AgentLoopMessage>,
                systemPrompt: String,
                activeToolNames: List<String>,
                allowToolCall: Boolean,
                contextReferenceIds: List<String>,
                cacheHints: List<String>,
                transcriptRevision: Long,
                onTextToken: suspend (String) -> Unit,
                onThinkingToken: suspend (String) -> Unit,
                onLifecycleEvent: suspend (AgentModelTurnLifecycleEvent) -> Unit,
            ): AgentModelTurnResult {
                onTurn()
                return AgentModelTurnResult(
                    assistantText = "ok",
                    toolCalls = emptyList(),
                    finishReason = AgentFinishReason.Stop,
                )
            }

            override suspend fun executeTools(calls: List<AgentToolCall>): List<AgentToolResult> = onTools(calls)
        }

    private fun config(): AgentLoopConfig =
        AgentLoopConfig(
            io =
                AgentLoopSessionIoParams(
                    provider = "TEST",
                    contextWindowTokens = 128_000u,
                    systemPrompt = "system",
                ),
        )

    private object NoOpLogging : LoggingPort {
        override fun debug(
            tag: String,
            message: String,
        ) {}

        override fun info(
            tag: String,
            message: String,
        ) {}

        override fun warning(
            tag: String,
            message: String,
        ) {}

        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) {}

        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
            correlationId: String?,
        ) {
            error(tag, message, throwable)
        }
    }
}
