// MockK justification: FfiAgentEngine/FfiSession are UniFFI-generated types with no fake; the loop's steer boundary is this seam (ENC-943).
@file:Suppress("ForbiddenMockKInTests")

package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.telemetry.CLOUD_STEER_FEED_OPERATION
import com.browntowndev.enclave.application.util.FakeToolStreamGatePort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionIoParams
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnLifecycleEvent
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CloudSteerActionTest {
    private val engine = mockk<FfiAgentEngine>(relaxed = true)
    private val session = mockk<FfiSession>(relaxed = true)
    private val actionLoop =
        RustAgentActionLoop(
            toolStreamGatePort = FakeToolStreamGatePort(),
            telemetry = FakeTelemetry(),
        )
    private val verbatim = "line one\nsteer this"
    private val envelope = SteeringEnvelope.modelFacing(verbatim)

    @Test
    fun `steer pending before call two is in that call once and not call one`() =
        runTest {
            val seen = mutableListOf<List<String>>()
            var folded = 0
            var foldedAt = 0
            var polls = 0
            val prior = message("chat-0", envelope)
            every {
                engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
            } returns FfiSteerSubmit.ACCEPTED
            every { engine.nextAction(session) } answers {
                polls += 1
                when (polls) {
                    1 -> FfiAgentAction.CallModel(request(listOf(message("u1", "hello"), prior)))
                    2 ->
                        FfiAgentAction.CallModel(
                            request(listOf(message("u1", "hello"), prior, message("s1", envelope))),
                        )
                    else -> FfiAgentAction.Finished
                }
            }
            val host =
                host(
                    onTurn = { messages -> seen += messages.map { it.content } },
                    onFolded = {
                        folded += 1
                        foldedAt = polls
                    },
                )

            channelFlow {
                with(actionLoop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
            }.toList()

            assertEquals(listOf("hello", envelope), seen[0])
            assertEquals(listOf("hello", envelope, envelope), seen[1])
            assertTrue(seen[1].last().endsWith(verbatim))
            assertEquals(1, folded)
            assertEquals(2, foldedAt)
            verify(atLeast = 1) { engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim) }
        }

    @Test
    fun `steer during the final model call is not consumed`() =
        runTest {
            var folded = 0
            every { engine.nextAction(session) } returnsMany
                listOf(
                    FfiAgentAction.CallModel(request(listOf(message("u1", "hello")))),
                    FfiAgentAction.Finished,
                )
            val host = host(onFolded = { folded += 1 })

            channelFlow {
                with(actionLoop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
            }.toList()

            assertEquals(0, folded)
            verify(atLeast = 1) { engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim) }
        }

    @Test
    fun `pending steer does not satisfy an outstanding tool batch`() =
        runTest {
            var tools = 0
            var folded = 0
            every { engine.nextAction(session) } returnsMany
                listOf(
                    FfiAgentAction.ExecuteTools(
                        listOf(
                            FfiToolCallRecord(
                                callId = "c1",
                                name = "web_search",
                                argumentsJson = "{}",
                                repairMetadata = null,
                            ),
                        ),
                    ),
                    FfiAgentAction.Finished,
                )
            val host =
                host(
                    onTools = {
                        tools += 1
                        listOf(
                            AgentToolResult(
                                callId = "c1",
                                resultJson = """{"ok":true}""",
                                softFailure = false,
                                truncated = false,
                            ),
                        )
                    },
                    onFolded = { folded += 1 },
                )

            val events =
                channelFlow {
                    with(actionLoop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
                }.toList()

            assertEquals(1, tools)
            assertEquals(0, folded)
            verify(atLeast = 1) { engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim) }
            verify(exactly = 0) { engine.clearSteer(session = any(), steerId = any()) }
            assertEquals(1, events.filterIsInstance<AgentLoopEvent.ToolCallsStarted>().size)
            assertEquals(AgentLoopEvent.Finished, events.last())
        }

    @Test
    fun `steer retracted during the tool batch is cleared before the next call`() =
        runTest {
            val seen = mutableListOf<List<String>>()
            var folded = 0
            var polls = 0
            var clearedAtPoll = -1
            every {
                engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
            } returns FfiSteerSubmit.ACCEPTED
            every { engine.clearSteer(session = session, steerId = "s1") } answers {
                clearedAtPoll = polls
                true
            }
            every { engine.nextAction(session) } answers {
                polls += 1
                when (polls) {
                    1 ->
                        FfiAgentAction.ExecuteTools(
                            listOf(
                                FfiToolCallRecord(
                                    callId = "c1",
                                    name = "web_search",
                                    argumentsJson = "{}",
                                    repairMetadata = null,
                                ),
                            ),
                        )
                    2 -> FfiAgentAction.CallModel(request(listOf(message("u1", "hello"))))
                    else -> FfiAgentAction.Finished
                }
            }
            val host =
                host(
                    onTurn = { messages -> seen += messages.map { it.content } },
                    onTools = {
                        listOf(
                            AgentToolResult(
                                callId = "c1",
                                resultJson = """{"ok":true}""",
                                softFailure = false,
                                truncated = false,
                            ),
                        )
                    },
                    onFolded = { folded += 1 },
                    retractDuringToolBatch = true,
                )

            channelFlow {
                with(actionLoop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
            }.toList()

            assertEquals(0, folded)
            assertEquals(listOf("hello"), seen.single())
            assertEquals(1, clearedAtPoll)
            verify(exactly = 1) { engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim) }
            verify(exactly = 1) { engine.clearSteer(session = session, steerId = "s1") }
        }

    // ENC-1232: the folded call fails permanently and the engine ends the turn.
    // The steer must roll back to pending (here: restored host-side), never both
    // consumed and pending, never lost consumed.
    @Test
    fun `folded steer rolls back when the provider call fails and the turn ends`() =
        runTest {
            val folded = mutableListOf<String>()
            val rolledBack = mutableListOf<String>()
            every {
                engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
            } returns FfiSteerSubmit.ACCEPTED
            every { engine.nextAction(session) } returnsMany
                listOf(
                    FfiAgentAction.CallModel(request(listOf(message("u1", "hello"), message("s1", envelope)))),
                    FfiAgentAction.Failed(
                        AgentException.GuardrailExceeded(
                            kind = "model_api_retries_exhausted",
                            detail = "provider exploded",
                        ),
                    ),
                )
            val host =
                host(
                    onFolded = { folded += it },
                    onFoldFailed = { rolledBack += it },
                    firstTurnError = IllegalStateException("provider exploded"),
                )

            val events =
                channelFlow {
                    with(actionLoop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
                }.toList()

            assertEquals(listOf("s1"), folded)
            assertEquals(listOf("s1"), rolledBack)
            assertTrue(events.last() is AgentLoopEvent.Failed)
            verify(exactly = 1) { engine.submitModelTurnFailure(session, any()) }
        }

    // ENC-1232: a transient failure rolls the steer back, and the retry request
    // (the engine re-sends the same folded request) folds it again exactly once.
    @Test
    fun `folded steer rolls back and folds again when the retry succeeds`() =
        runTest {
            val seen = mutableListOf<List<String>>()
            val folded = mutableListOf<String>()
            val rolledBack = mutableListOf<String>()
            every {
                engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
            } returns FfiSteerSubmit.ACCEPTED
            val foldedRequest = request(listOf(message("u1", "hello"), message("s1", envelope)))
            every { engine.nextAction(session) } returnsMany
                listOf(
                    FfiAgentAction.CallModel(foldedRequest),
                    FfiAgentAction.CallModel(foldedRequest),
                    FfiAgentAction.Finished,
                )
            val host =
                host(
                    onTurn = { messages -> seen += messages.map { it.content } },
                    onFolded = { folded += it },
                    onFoldFailed = { rolledBack += it },
                    firstTurnError = IllegalStateException("provider exploded"),
                )

            val events =
                channelFlow {
                    with(actionLoop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
                }.toList()

            assertEquals(listOf("s1", "s1"), folded)
            assertEquals(listOf("s1"), rolledBack)
            assertEquals(listOf("hello", envelope), seen[0])
            assertEquals(listOf("hello", envelope), seen[1])
            assertEquals(AgentLoopEvent.Finished, events.last())
        }

    // ENC-1232: cancelling the folded provider call rolls the steer back
    // (NonCancellable) before the CancellationException escapes the loop.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `cancel during the folded provider call rolls the steer back`() =
        runTest {
            val folded = mutableListOf<String>()
            val rolledBack = mutableListOf<String>()
            every {
                engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
            } returns FfiSteerSubmit.ACCEPTED
            every { engine.nextAction(session) } returns
                FfiAgentAction.CallModel(request(listOf(message("u1", "hello"), message("s1", envelope))))
            val host =
                host(
                    onFolded = { folded += it },
                    onFoldFailed = { rolledBack += it },
                    hangFirstTurn = true,
                )

            val job =
                backgroundScope.launch {
                    runCatching {
                        channelFlow {
                            with(actionLoop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
                        }.toList()
                    }
                }
            runCurrent()
            assertEquals(listOf("s1"), folded)
            assertTrue(rolledBack.isEmpty())

            job.cancel()
            job.join()

            assertEquals(listOf("s1"), rolledBack)
            assertTrue(job.isCancelled)
        }

    // ENC-1232 F4: provider success alone is not delivery. Only a successful
    // engine submit counts, so a submit failure rolls the folded steer back.
    @Test
    fun `submit failure after provider success rolls the folded steer back`() =
        runTest {
            val folded = mutableListOf<String>()
            val rolledBack = mutableListOf<String>()
            every {
                engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
            } returns FfiSteerSubmit.ACCEPTED
            every { engine.nextAction(session) } returns
                FfiAgentAction.CallModel(request(listOf(message("u1", "hello"), message("s1", envelope))))
            every { engine.submitModelResponse(session, any()) } throws
                AgentException.RepairFailed("web_search", "boom")
            val host =
                host(
                    onFolded = { folded += it },
                    onFoldFailed = { rolledBack += it },
                )

            val events =
                channelFlow {
                    with(actionLoop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
                }.toList()

            assertEquals(listOf("s1"), folded)
            assertEquals(listOf("s1"), rolledBack)
            assertTrue(events.last() is AgentLoopEvent.Failed)
            verify(exactly = 0) { engine.submitModelTurnFailure(session, any()) }
        }

    // ENC-1232 F6: a cancel landing after submitModelResponse succeeded keeps
    // the steer consumed; no rollback fires.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `cancel after the response submits does not roll the steer back`() =
        runTest {
            val folded = mutableListOf<String>()
            val rolledBack = mutableListOf<String>()
            var jobRef: Job? = null
            every {
                engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
            } returns FfiSteerSubmit.ACCEPTED
            every { engine.nextAction(session) } returnsMany
                listOf(
                    FfiAgentAction.CallModel(request(listOf(message("u1", "hello"), message("s1", envelope)))),
                    FfiAgentAction.Finished,
                )
            every { engine.submitModelResponse(session, any()) } answers {
                jobRef?.cancel()
                Unit
            }
            val host =
                host(
                    onFolded = { folded += it },
                    onFoldFailed = { rolledBack += it },
                )

            val job =
                backgroundScope.launch {
                    runCatching {
                        channelFlow {
                            with(actionLoop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
                        }.toList()
                    }
                }
            jobRef = job
            job.join()

            assertEquals(listOf("s1"), folded)
            assertTrue(rolledBack.isEmpty())
            assertTrue(job.isCancelled)
        }

    // ENC-1232 F6/F1: a failing rollback host never replaces the provider
    // failure. The Error escapes the rollback helper and lands suppressed on
    // the original provider error, which surfaces unchanged as the cause.
    @Test
    fun `a rollback host failure never replaces the provider failure`() =
        runTest {
            val providerError = IllegalStateException("provider exploded")
            val folded = mutableListOf<String>()
            val rolledBack = mutableListOf<String>()
            every {
                engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
            } returns FfiSteerSubmit.ACCEPTED
            val reportSlot = slot<FfiModelTurnFailureReport>()
            every { engine.submitModelTurnFailure(session, capture(reportSlot)) } answers { }
            var actions = 0
            every { engine.nextAction(session) } answers {
                actions += 1
                if (actions == 1) {
                    FfiAgentAction.CallModel(request(listOf(message("u1", "hello"), message("s1", envelope))))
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
                host(
                    onFolded = { folded += it },
                    onFoldFailed = {
                        rolledBack += it
                        throw AssertionError("rollback boom")
                    },
                    firstTurnError = providerError,
                )

            val events =
                channelFlow {
                    with(actionLoop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
                }.toList()

            assertEquals(listOf("s1"), folded)
            assertEquals(listOf("s1"), rolledBack)
            val failed = events.last() as AgentLoopEvent.Failed
            val cause = requireNotNull((failed.cause as AgentFailureException).cause) { "failed cause must carry the provider error" }
            // Identity is not asserted: stacktrace recovery copies the throwable
            // across the Dispatchers.IO hop in runModelTurn (same type/message,
            // new instance), so the provider failure is checked by what it is.
            assertEquals("provider exploded", cause.message)
            assertTrue(cause !is AssertionError)
            assertTrue(cause.suppressed.any { it.message == "rollback boom" })
        }


    // ENC-1259 / ENC-1282: a rejected submit must surface as a warning and a
    // typed OperationOutcome carrying only the steer id and rejection reason,
    // never the steer text.
    @Test
    fun `rejected submit logs the engine result without the steer text`() =
        runTest {
            withRecordingDebugLog { logging ->
                val telemetry = FakeTelemetry()
                val loop =
                    RustAgentActionLoop(
                        toolStreamGatePort = FakeToolStreamGatePort(),
                        telemetry = telemetry,
                    )
                var folded = 0
                every {
                    engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
                } returns FfiSteerSubmit.REJECTED_NOT_ACCEPTING
                every { engine.nextAction(session) } returnsMany
                    listOf(
                        FfiAgentAction.CallModel(request(listOf(message("u1", "hello")))),
                        FfiAgentAction.Finished,
                    )
                val host = host(onFolded = { folded += 1 })

                val events =
                    channelFlow {
                        with(loop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
                    }.toList()

                assertEquals(0, folded)
                assertEquals(AgentLoopEvent.Finished, events.last())
                assertTrue(
                    logging.warningCalls.any {
                        it.second == "cloud_steer_submit_rejected steerId=s1 result=REJECTED_NOT_ACCEPTING"
                    },
                )
                assertTrue(logging.warningCalls.none { it.second.contains(verbatim) })
                // Deduplicated per (steerId, errorType) and does not cascade into copy-count mismatch.
                val emitted = telemetry.emittedEvents.filterIsInstance<OperationOutcome>()
                assertEquals(1, emitted.size)
                assertCloudSteerOutcome(
                    outcome = emitted.single(),
                    expectedErrorType = OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_NOT_ACCEPTING,
                )
            }
        }

    @Test
    fun `all FfiSteerSubmit rejections emit their matching expected OperationErrorType`() =
        runTest {
            val cases =
                listOf(
                    FfiSteerSubmit.REJECTED_BLANK to OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_BLANK,
                    FfiSteerSubmit.REJECTED_NOT_ACCEPTING to OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_NOT_ACCEPTING,
                    FfiSteerSubmit.REJECTED_ALREADY_PENDING to OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_ALREADY_PENDING,
                    FfiSteerSubmit.REJECTED_ALREADY_CONSUMED to OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_ALREADY_CONSUMED,
                )
            cases.forEach { (rejection, expectedErrorType) ->
                val telemetry = FakeTelemetry()
                val loop =
                    RustAgentActionLoop(
                        toolStreamGatePort = FakeToolStreamGatePort(),
                        telemetry = telemetry,
                    )
                every {
                    engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
                } returns rejection
                every { engine.nextAction(session) } returnsMany
                    listOf(
                        FfiAgentAction.CallModel(request(listOf(message("u1", "hello")))),
                        FfiAgentAction.Finished,
                    )

                channelFlow {
                    with(loop) { runActionLoop(engine = engine, session = session, host = host(), config = config()) }
                }.toList()

                val emitted = telemetry.emittedEvents.filterIsInstance<OperationOutcome>()
                assertEquals(1, emitted.size)
                assertCloudSteerOutcome(outcome = emitted.single(), expectedErrorType = expectedErrorType)
            }
        }

    // ENC-1259 / ENC-1282: a CallModel built without the folded envelope copy
    // (never folded, or content/id mismatch) must surface the copy count.
    @Test
    fun `call model with zero envelope copies logs the copy count mismatch`() =
        runTest {
            withRecordingDebugLog { logging ->
                val telemetry = FakeTelemetry()
                val loop =
                    RustAgentActionLoop(
                        toolStreamGatePort = FakeToolStreamGatePort(),
                        telemetry = telemetry,
                    )
                var folded = 0
                every {
                    engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
                } returns FfiSteerSubmit.ACCEPTED
                every { engine.nextAction(session) } returnsMany
                    listOf(
                        FfiAgentAction.CallModel(request(listOf(message("u1", "hello")))),
                        FfiAgentAction.Finished,
                    )
                val host = host(onFolded = { folded += 1 })

                channelFlow {
                    with(loop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
                }.toList()

                assertEquals(0, folded)
                val mismatches =
                    logging.warningCalls.map { it.second }.filter {
                        it.startsWith("cloud_steer_fold_copy_count_mismatch")
                    }
                assertEquals(
                    listOf("cloud_steer_fold_copy_count_mismatch steerId=s1 copies=0 expected=1"),
                    mismatches,
                )
                assertTrue(logging.warningCalls.none { it.second.contains(verbatim) })
                assertCloudSteerOutcome(
                    outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single(),
                    expectedErrorType = OperationErrorType.CLOUD_STEER_FOLD_COPY_COUNT_MISMATCH,
                )
            }
        }

    // ENC-1259 / ENC-1282 + ENC-1355: more than one envelope copy still logs the
    // mismatch, but the steer folds and consumes host-side once instead of
    // staying pending (a pending copy would degrade plain at settle and replay).
    @Test
    fun `call model with two envelope copies logs the mismatch and consumes once`() =
        runTest {
            withRecordingDebugLog { logging ->
                val telemetry = FakeTelemetry()
                val loop =
                    RustAgentActionLoop(
                        toolStreamGatePort = FakeToolStreamGatePort(),
                        telemetry = telemetry,
                    )
                var folded = 0
                every {
                    engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
                } returns FfiSteerSubmit.ACCEPTED
                every { engine.nextAction(session) } returnsMany
                    listOf(
                        FfiAgentAction.CallModel(
                            request(listOf(message("u1", "hello"), message("s1", envelope), message("s1", envelope))),
                        ),
                        FfiAgentAction.Finished,
                    )
                val host = host(onFolded = { folded += 1 })

                channelFlow {
                    with(loop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
                }.toList()

                assertEquals(1, folded)
                val mismatches =
                    logging.warningCalls.map { it.second }.filter {
                        it.startsWith("cloud_steer_fold_copy_count_mismatch")
                    }
                assertEquals(
                    listOf("cloud_steer_fold_copy_count_mismatch steerId=s1 copies=2 expected=1"),
                    mismatches,
                )
                // The mismatch failure stays recorded beside the fold success:
                // delivery happened once, the double-fold anomaly stays visible.
                val emitted = telemetry.emittedEvents.filterIsInstance<OperationOutcome>()
                assertEquals(2, emitted.size)
                assertCloudSteerOutcome(
                    outcome = emitted.single { it.outcome == OperationOutcomeKind.FAILURE },
                    expectedErrorType = OperationErrorType.CLOUD_STEER_FOLD_COPY_COUNT_MISMATCH,
                )
                assertEquals(
                    OperationOutcomeKind.SUCCESS,
                    emitted.single { it.outcome == OperationOutcomeKind.SUCCESS }.outcome,
                )
            }
        }

    // ENC-1259 / ENC-1282: retracting host-side while the engine no longer queues the
    // steer (clearSteer false) is a distinct race and must surface as such.
    @Test
    fun `clear miss on retract logs the clear miss`() =
        runTest {
            withRecordingDebugLog { logging ->
                val telemetry = FakeTelemetry()
                val loop =
                    RustAgentActionLoop(
                        toolStreamGatePort = FakeToolStreamGatePort(),
                        telemetry = telemetry,
                    )
                val seen = mutableListOf<List<String>>()
                var folded = 0
                every {
                    engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
                } returns FfiSteerSubmit.ACCEPTED
                every { engine.clearSteer(session = session, steerId = "s1") } returns false
                every { engine.nextAction(session) } returnsMany
                    listOf(
                        FfiAgentAction.ExecuteTools(
                            listOf(
                                FfiToolCallRecord(
                                    callId = "c1",
                                    name = "web_search",
                                    argumentsJson = "{}",
                                    repairMetadata = null,
                                ),
                            ),
                        ),
                        FfiAgentAction.CallModel(request(listOf(message("u1", "hello")))),
                        FfiAgentAction.Finished,
                    )
                val host =
                    host(
                        onTurn = { messages -> seen += messages.map { it.content } },
                        onTools = {
                            listOf(
                                AgentToolResult(
                                    callId = "c1",
                                    resultJson = """{"ok":true}""",
                                    softFailure = false,
                                    truncated = false,
                                ),
                            )
                        },
                        onFolded = { folded += 1 },
                        retractDuringToolBatch = true,
                    )

                channelFlow {
                    with(loop) { runActionLoop(engine = engine, session = session, host = host, config = config()) }
                }.toList()

                assertEquals(0, folded)
                assertEquals(listOf("hello"), seen.single())
                assertTrue(
                    logging.warningCalls.any { it.second == "cloud_steer_clear_missed steerId=s1" },
                )
                val clearOutcome =
                    telemetry.emittedEvents
                        .filterIsInstance<OperationOutcome>()
                        .single { it.errorType == OperationErrorType.CLOUD_STEER_CLEAR_MISSED }
                assertCloudSteerOutcome(
                    outcome = clearOutcome,
                    expectedErrorType = OperationErrorType.CLOUD_STEER_CLEAR_MISSED,
                )
            }
        }

    @Test
    fun `telemetry emit failure on rejected submit degrades cleanly and logs warning`() =
        runTest {
            withRecordingDebugLog { logging ->
                val telemetry = FakeTelemetry().apply { emitFailure = RuntimeException("outbox full") }
                val loop =
                    RustAgentActionLoop(
                        toolStreamGatePort = FakeToolStreamGatePort(),
                        telemetry = telemetry,
                    )
                every {
                    engine.submitSteer(session = session, steerId = "s1", verbatim = verbatim)
                } returns FfiSteerSubmit.REJECTED_NOT_ACCEPTING
                every { engine.nextAction(session) } returnsMany
                    listOf(
                        FfiAgentAction.CallModel(request(listOf(message("u1", "hello")))),
                        FfiAgentAction.Finished,
                    )

                val events =
                    channelFlow {
                        with(loop) { runActionLoop(engine = engine, session = session, host = host(), config = config()) }
                    }.toList()

                assertEquals(AgentLoopEvent.Finished, events.last())
                assertTrue(
                    logging.warningCalls.any {
                        it.second.contains("Failed to emit cloud steer outcome (cloud_steer_submit_rejected_not_accepting): RuntimeException")
                    },
                )
            }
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

    private fun request(messages: List<FfiAgentMessage>): FfiModelRequest =
        FfiModelRequest(
            sessionMessages = messages,
            systemPrompt = "system",
            activeTools = emptyList(),
            allowToolCall = true,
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
            retryAfterMs = null,
            modelRetryAttempt = null,
        )

    private fun message(
        id: String,
        content: String,
    ): FfiAgentMessage =
        FfiAgentMessage(
            id = id,
            role = FfiAgentRole.USER,
            content = content,
            metadataJson = "null",
        )

    private fun host(
        onTurn: (List<AgentLoopMessage>) -> Unit = {},
        onTools: suspend (List<AgentToolCall>) -> List<AgentToolResult> = { emptyList() },
        onFolded: (String) -> Unit = {},
        onFoldFailed: (String) -> Unit = {},
        firstTurnError: Throwable? = null,
        hangFirstTurn: Boolean = false,
        retractDuringToolBatch: Boolean = false,
    ): AgentLoopHostCallbacks =
        object : AgentLoopHostCallbacks {
            private var pending: CloudSteerSubmit? = CloudSteerSubmit(id = "s1", verbatim = verbatim)
            private var foldedId: String? = null
            private var turns = 0

            override suspend fun pendingCloudSteer(): CloudSteerSubmit? = pending

            override suspend fun onCloudSteerFolded(steerId: String) {
                pending = null
                foldedId = steerId
                onFolded(steerId)
            }

            override suspend fun onCloudSteerFoldFailed(steerId: String) {
                if (steerId == foldedId) {
                    pending = CloudSteerSubmit(id = steerId, verbatim = verbatim)
                }
                onFoldFailed(steerId)
            }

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
                turns += 1
                onTurn(sessionMessages)
                if (hangFirstTurn && turns == 1) {
                    delay(60_000L)
                }
                if (turns == 1) {
                    firstTurnError?.let { throw it }
                }
                return AgentModelTurnResult(
                    assistantText = "ok",
                    toolCalls = emptyList(),
                    finishReason = AgentFinishReason.Stop,
                )
            }

            override suspend fun executeTools(calls: List<AgentToolCall>): List<AgentToolResult> {
                if (retractDuringToolBatch) {
                    pending = null
                }
                return onTools(calls)
            }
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
}
