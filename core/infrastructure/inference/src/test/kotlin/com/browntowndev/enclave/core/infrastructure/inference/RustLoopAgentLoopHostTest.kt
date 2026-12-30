// MockK justification: RustLoopAgentLoopHost takes 17 collaborators; the steer
// callbacks exercised here touch only options, the steer feed, and logging, so
// the unused slots (inner service, tool executor, compaction delegate, rolling
// summarizer) are relaxed mocks while the feed chain runs on real fakes.
@file:Suppress("ForbiddenMockKInTests")

package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferenceTranscriptPort
import com.browntowndev.enclave.application.telemetry.CLOUD_STEER_FEED_OPERATION
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.application.usecase.chat.TurnSession
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.chat.submitSteer
import com.browntowndev.enclave.application.usecase.inference.AgentTurnTaintTracker
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnUsage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import java.math.BigDecimal
import com.browntowndev.enclave.domain.util.HarnessOutputSanitizer
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

// ENC-1259: the folded-consume and rollback Booleans from CloudTurnSteerFeed
// were discarded by the host. A false result now surfaces as a warning that
// carries only the steer id and a reason token, never steer content.
class RustLoopAgentLoopHostTest {
    private val chatId = ChatId("chat")
    private val assistantMessageId = MessageId("assistant")
    private val key = ActiveChatTurnKey(chatId, assistantMessageId)
    private val verbatim = "line one\nplease keep this secret steer text"

    @Test
    fun `folded consume returning false logs the missed consume`() =
        runTest {
            withRecordingDebugLog { logging ->
                val harness = harness()
                val steerId = harness.steerId
                val telemetry = FakeTelemetry()
                val host = host(telemetry = telemetry, feed = harness.feed)

                host.onCloudSteerFolded("someone-else")

                assertTrue(
                    logging.warningCalls.any {
                        it.second ==
                            "cloud_steer_fold_consume_missed steerId=someone-else reason=consume_returned_false"
                    },
                )
                assertTrue(logging.warningCalls.none { it.second.contains(verbatim) })
                assertCloudSteerOutcome(
                    outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single(),
                    expectedErrorType = OperationErrorType.CLOUD_STEER_CONSUME_RETURNED_FALSE,
                )
                // Semantics unchanged: the pending steer is still pending.
                assertEquals(steerId, harness.feed.peek(key)?.id)
            }
        }

    @Test
    fun `folded consume returning true logs nothing and consumes`() =
        runTest {
            withRecordingDebugLog { logging ->
                val harness = harness()
                val telemetry = FakeTelemetry()
                val host = host(telemetry = telemetry, feed = harness.feed)

                host.onCloudSteerFolded(harness.steerId)

                assertTrue(logging.warningCalls.none { it.second.contains("cloud_steer") })
                val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
                assertEquals(CLOUD_STEER_FEED_OPERATION, outcome.operationName.value)
                assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
                assertEquals(null, outcome.errorType)
                assertNull(harness.feed.peek(key))
            }
        }

    @Test
    fun `folded rollback returning false logs the missed rollback`() =
        runTest {
            withRecordingDebugLog { logging ->
                val harness = harness()
                val telemetry = FakeTelemetry()
                val host = host(telemetry = telemetry, feed = harness.feed)

                host.onCloudSteerFoldFailed("someone-else")

                assertTrue(
                    logging.warningCalls.any {
                        it.second ==
                            "cloud_steer_fold_rollback_missed steerId=someone-else reason=rollback_returned_false"
                    },
                )
                assertTrue(logging.warningCalls.none { it.second.contains(verbatim) })
                assertCloudSteerOutcome(
                    outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single(),
                    expectedErrorType = OperationErrorType.CLOUD_STEER_ROLLBACK_RETURNED_FALSE,
                )
                assertEquals(harness.steerId, harness.feed.peek(key)?.id)
            }
        }

    @Test
    fun `folded rollback returning true logs nothing and restores pending`() =
        runTest {
            withRecordingDebugLog { logging ->
                val harness = harness()
                val telemetry = FakeTelemetry()
                val host = host(telemetry = telemetry, feed = harness.feed)

                host.onCloudSteerFolded(harness.steerId)
                host.onCloudSteerFoldFailed(harness.steerId)

                assertTrue(logging.warningCalls.none { it.second.contains("cloud_steer") })
                val outcomes = telemetry.emittedEvents.filterIsInstance<OperationOutcome>()
                assertEquals(2, outcomes.size)
                outcomes.forEach { outcome ->
                    assertEquals(CLOUD_STEER_FEED_OPERATION, outcome.operationName.value)
                    assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
                    assertEquals(null, outcome.errorType)
                }
                assertEquals(verbatim, harness.feed.peek(key)?.verbatim)
            }
        }

    @Test
    fun `folded consume without a turn key logs the missing key`() =
        runTest {
            withRecordingDebugLog { logging ->
                val harness = harness()
                val telemetry = FakeTelemetry()
                val host =
                    host(

                        telemetry = telemetry,
                        feed = harness.feed,
                        options = GenerationOptions(reasoningBudget = 0),
                    )

                host.onCloudSteerFolded(harness.steerId)

                assertTrue(
                    logging.warningCalls.any {
                        it.second == "cloud_steer_fold_consume_missed steerId=${harness.steerId} reason=no_turn_key"
                    },
                )
                assertCloudSteerOutcome(
                    outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single(),
                    expectedErrorType = OperationErrorType.CLOUD_STEER_NO_TURN_KEY,
                )
                assertEquals(verbatim, harness.feed.peek(key)?.verbatim)
            }
        }

    @Test
    fun `folded consume without a steer feed logs the missing feed`() =
        runTest {
            withRecordingDebugLog { logging ->
                val harness = harness()
                val telemetry = FakeTelemetry()
                val host = host(telemetry = telemetry, feed = null)

                host.onCloudSteerFolded(harness.steerId)

                assertTrue(
                    logging.warningCalls.any {
                        it.second == "cloud_steer_fold_consume_missed steerId=${harness.steerId} reason=no_feed"
                    },
                )
                assertCloudSteerOutcome(
                    outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single(),
                    expectedErrorType = OperationErrorType.CLOUD_STEER_NO_FEED,
                )
            }
        }

    @Test
    fun `folded rollback without a turn key logs the missing key`() =
        runTest {
            withRecordingDebugLog { logging ->
                val harness = harness()
                val telemetry = FakeTelemetry()
                val host =
                    host(

                        telemetry = telemetry,
                        feed = harness.feed,
                        options = GenerationOptions(reasoningBudget = 0),
                    )

                host.onCloudSteerFoldFailed(harness.steerId)

                assertTrue(
                    logging.warningCalls.any {
                        it.second == "cloud_steer_fold_rollback_missed steerId=${harness.steerId} reason=no_turn_key"
                    },
                )
                assertTrue(logging.warningCalls.none { it.second.contains(verbatim) })
                assertCloudSteerOutcome(
                    outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single(),
                    expectedErrorType = OperationErrorType.CLOUD_STEER_NO_TURN_KEY,
                )
                // Semantics unchanged: the pending steer is still pending.
                assertEquals(verbatim, harness.feed.peek(key)?.verbatim)
            }
        }

    @Test
    fun `folded rollback without a steer feed logs the missing feed`() =
        runTest {
            withRecordingDebugLog { logging ->
                val harness = harness()
                val telemetry = FakeTelemetry()
                val host = host(telemetry = telemetry, feed = null)

                host.onCloudSteerFoldFailed(harness.steerId)

                assertTrue(
                    logging.warningCalls.any {
                        it.second == "cloud_steer_fold_rollback_missed steerId=${harness.steerId} reason=no_feed"
                    },
                )
                assertTrue(logging.warningCalls.none { it.second.contains(verbatim) })
                assertCloudSteerOutcome(
                    outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single(),
                    expectedErrorType = OperationErrorType.CLOUD_STEER_NO_FEED,
                )
                // Semantics unchanged: the pending steer is still pending.
                assertEquals(verbatim, harness.feed.peek(key)?.verbatim)
            }
        }

    @Test
    fun `telemetry emit failure on missed consume degrades cleanly and logs warning`() =
        runTest {
            withRecordingDebugLog { logging ->
                val harness = harness()
                val telemetry = FakeTelemetry().apply { emitFailure = RuntimeException("outbox full") }
                val host = host(telemetry = telemetry, feed = harness.feed)

                host.onCloudSteerFolded("someone-else")

                assertTrue(
                    logging.warningCalls.any {
                        it.second.contains("Failed to emit cloud steer outcome (cloud_steer_consume_returned_false): RuntimeException")
                    },
                )
                assertEquals(harness.steerId, harness.feed.peek(key)?.id)
            }
        }

    @Test
    fun `completeModelTurn emits fallback resolved model slug and sanitized provider on success`() =
        runTest {
            val telemetry = FakeTelemetry()
            val inner =
                mockk<RustCompatibleInferenceService>(relaxed = true) {
                    every { resolvedModelId } returns "requested/model:free"
                    every { telemetryProvider } returns "https://us-central1-enclave.cloudfunctions.net/inferenceProxy?secret=1"
                    every { baseUrl } returns "https://us-central1-enclave.cloudfunctions.net/inferenceProxy?secret=1"
                    coEvery {
                        completeSingleTurn(any(), any(), any(), any(), any(), any(), any(), any(), any())
                    } returns
                        AgentModelTurnResult(
                            assistantText = "ok",
                            toolCalls = emptyList(),
                            finishReason = AgentFinishReason.Stop,
                            resolvedModelId = "nvidia/nemotron-3.5-lightning:free",
                        )
                }
            val emittedFlags = mutableListOf<Boolean>()
            val host = host(feed = null, telemetry = telemetry, inner = inner, onAttemptOutcomeEmitted = { emittedFlags.add(it) })

            host.completeModelTurn(
                sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi")),
                systemPrompt = "",
                activeToolNames = emptyList(),
                allowToolCall = false,
                contextReferenceIds = emptyList(),
                cacheHints = emptyList(),
                transcriptRevision = 0L,
                onTextToken = {},
                onThinkingToken = {},
                onLifecycleEvent = {},
            )

            val outcome = telemetry.emittedEvents.filterIsInstance<InferenceOutcome>().single()
            assertTrue(outcome.success)
            assertEquals("nvidia/nemotron-3.5-lightning:free", outcome.modelId.value)
            assertEquals("https://us-central1-enclave.cloudfunctions.net/inferenceProxy", outcome.provider.value)
            assertEquals(listOf(false), emittedFlags)
        }

    @Test
    fun `completeModelTurn emits usage tokens cache hit rate and reported cost metrics`() =
        runTest {
            val telemetry = FakeTelemetry()
            val inner =
                mockk<RustCompatibleInferenceService>(relaxed = true) {
                    every { resolvedModelId } returns "openai/gpt-5"
                    every { telemetryProvider } returns "https://openrouter.ai/api/v1"
                    every { baseUrl } returns "https://openrouter.ai/api/v1"
                    coEvery {
                        completeSingleTurn(any(), any(), any(), any(), any(), any(), any(), any(), any())
                    } returns
                        AgentModelTurnResult(
                            assistantText = "ok",
                            toolCalls = emptyList(),
                            finishReason = AgentFinishReason.Stop,
                            resolvedModelId = "openai/gpt-5",
                            usage =
                                AgentModelTurnUsage(
                                    inputTokens = 100,
                                    outputTokens = 40,
                                    cacheReadInputTokens = 25,
                                    reportedCostUsd = BigDecimal("0.0125"),
                                ),
                        )
                }
            val host = host(feed = null, telemetry = telemetry, inner = inner)

            host.completeModelTurn(
                sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi")),
                systemPrompt = "",
                activeToolNames = emptyList(),
                allowToolCall = false,
                contextReferenceIds = emptyList(),
                cacheHints = emptyList(),
                transcriptRevision = 0L,
                onTextToken = {},
                onThinkingToken = {},
                onLifecycleEvent = {},
            )

            val outcome = telemetry.emittedEvents.filterIsInstance<InferenceOutcome>().single()
            assertEquals(40, outcome.tokenCount)
            assertEquals(BigDecimal("0.0125"), outcome.costUsd)
            val metrics =
                telemetry.emittedEvents
                    .filterIsInstance<ProviderMetric>()
                    .associate { it.metricName.value to it.metricValue }
            assertEquals(40.0, metrics["output_tokens"])
            assertTrue(metrics.containsKey("tokens_per_second"))
            assertEquals(0.25, metrics["cache_hit_rate"]!!, 1e-9)
        }

    @Test
    fun `completeModelTurn emits local slug and failure outcome on exception and skips cancellation`() =
        runTest {
            val telemetry = FakeTelemetry()
            val inner =
                mockk<RustCompatibleInferenceService>(relaxed = true) {
                    every { resolvedModelId } returns "local-gemma-3"
                    every { telemetryProvider } returns "local"
                    every { baseUrl } returns null
                    coEvery {
                        completeSingleTurn(any(), any(), any(), any(), any(), any(), any(), any(), any())
                    } throws java.net.SocketTimeoutException("timed out")
                }
            val emittedFlags = mutableListOf<Boolean>()
            val host = host(feed = null, telemetry = telemetry, inner = inner, onAttemptOutcomeEmitted = { emittedFlags.add(it) })

            val error =
                runCatching {
                    host.completeModelTurn(
                        sessionMessages = listOf(AgentLoopMessage(id = "u1", role = Role.USER, content = "hi")),
                        systemPrompt = "",
                        activeToolNames = emptyList(),
                        allowToolCall = false,
                        contextReferenceIds = emptyList(),
                        cacheHints = emptyList(),
                        transcriptRevision = 0L,
                        onTextToken = {},
                        onThinkingToken = {},
                        onLifecycleEvent = {},
                    )
                }.exceptionOrNull()

            assertTrue(error is java.net.SocketTimeoutException)
            val outcome = telemetry.emittedEvents.filterIsInstance<InferenceOutcome>().single()
            assertFalse(outcome.success)
            assertEquals("local-gemma-3", outcome.modelId.value)
            assertEquals("local", outcome.provider.value)
            assertEquals(OperationErrorType.NETWORK_TIMEOUT, outcome.errorType)
            assertEquals(listOf(true), emittedFlags)

            val cancelTelemetry = FakeTelemetry()
            val cancelInner =
                mockk<RustCompatibleInferenceService>(relaxed = true) {
                    coEvery {
                        completeSingleTurn(any(), any(), any(), any(), any(), any(), any(), any(), any())
                    } throws CancellationException("cancelled")
                }
            val cancelHost = host(feed = null, telemetry = cancelTelemetry, inner = cancelInner)
            val cancelError =
                runCatching {
                    cancelHost.completeModelTurn(
                        sessionMessages = emptyList(),
                        systemPrompt = "",
                        activeToolNames = emptyList(),
                        allowToolCall = false,
                        contextReferenceIds = emptyList(),
                        cacheHints = emptyList(),
                        transcriptRevision = 0L,
                        onTextToken = {},
                        onThinkingToken = {},
                        onLifecycleEvent = {},
                    )
                }.exceptionOrNull()
            assertTrue(cancelError is CancellationException)
            assertTrue(cancelTelemetry.emittedEvents.isEmpty())
        }

    private fun assertCloudSteerOutcome(
        outcome: OperationOutcome,
        expectedErrorType: OperationErrorType,
    ) {
        assertEquals(CLOUD_STEER_FEED_OPERATION, outcome.operationName.value)
        assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
        assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
        assertEquals(expectedErrorType, outcome.errorType)
        assertEquals(false, outcome.isTerminal)
        assertEquals(null, outcome.correlationId)
    }

    private fun host(
        feed: CloudTurnSteerFeed?,
        telemetry: FakeTelemetry = FakeTelemetry(),
        options: GenerationOptions = GenerationOptions(
            reasoningBudget = 0,
            chatId = chatId,
            assistantMessageId = assistantMessageId,
        ),
        inner: RustCompatibleInferenceService = mockk(relaxed = true),
        onAttemptOutcomeEmitted: (Boolean) -> Unit = {},
    ): RustLoopAgentLoopHost =
        RustLoopAgentLoopHost(
            inner = inner,
            options = options,
            taintTracker = AgentTurnTaintTracker(),
            rustLoopToolExecutor = mockk(relaxed = true),
            compactionSummarizerDelegate = mockk(relaxed = true),
            rollingSummarizer = mockk(relaxed = true),
            transcriptBuilder = RustLoopTranscriptBuilder(NoopCommittedInferenceTranscriptPort),
            modelType = ModelType.DEFAULT,
            toolActivationRegistry = ToolSessionActivationRegistry(),
            harnessOutputBuffer = HarnessOutputSanitizer.StreamBuffer(),
            modelTurnInProgress = AtomicBoolean(false),
            telemetrySequenceIndex = AtomicInteger(0),
            buildContextSidecars = { null },
            onProviderTranscript = {},
            sendEvent = {},
            telemetry = telemetry,
            cloudTurnSteerFeed = feed,
            onAttemptOutcomeEmitted = onAttemptOutcomeEmitted,
        )

    private suspend fun harness(): Harness {
        val messages = FakeMessagePort()
        val chatPort = FakeChatPort()
        chatPort.seedMessages(
            listOf(
                Message(
                    id = assistantMessageId,
                    chatId = chatId,
                    content = Content("partial"),
                    role = Role.ASSISTANT,
                    messageState = MessageState.PROCESSING,
                ),
            ),
        )
        val factory =
            TurnSessionFactory(
                chatPort = chatPort,
                snapshotPort = FakeActiveChatTurnSnapshotPort(),
                clock = TestClock(),
                embeddingEngine = FakeEmbeddingEngine(),
                messagePort = messages,
                extractedUrlTracker = FakeExtractedUrlTracker(),
            )
        val session =
            factory.start(
                mode = Mode.DEFAULT,
                key = key,
                userMessageId = MessageId("user"),
                primaryModelType = ModelType.DEFAULT,
            )
        val registry = TurnSessionRegistry()
        registry.register(session)
        session.start()
        val submitted = session.submitSteer(verbatim) as SteerSubmitResult.Accepted
        return Harness(session, CloudTurnSteerFeed(registry), submitted.row.id.value)
    }

    private class Harness(
        val session: TurnSession,
        val feed: CloudTurnSteerFeed,
        val steerId: String,
    )
}
