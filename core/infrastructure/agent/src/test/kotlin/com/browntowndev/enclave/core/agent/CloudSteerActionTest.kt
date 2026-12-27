// MockK justification: FfiAgentEngine/FfiSession are UniFFI-generated types with no fake; the loop's steer boundary is this seam (ENC-943).
@file:Suppress("ForbiddenMockKInTests")

package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.util.FakeToolStreamGatePort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionIoParams
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CloudSteerActionTest {
    private val engine = mockk<FfiAgentEngine>(relaxed = true)
    private val session = mockk<FfiSession>(relaxed = true)
    private val actionLoop = RustAgentActionLoop(NoOpLogging, FakeToolStreamGatePort())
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
        retractDuringToolBatch: Boolean = false,
    ): AgentLoopHostCallbacks =
        object : AgentLoopHostCallbacks {
            private var pending: CloudSteerSubmit? = CloudSteerSubmit(id = "s1", verbatim = verbatim)

            override suspend fun pendingCloudSteer(): CloudSteerSubmit? = pending

            override suspend fun onCloudSteerFolded(steerId: String) {
                pending = null
                onFolded(steerId)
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
            ): AgentModelTurnResult {
                onTurn(sessionMessages)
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

    private object NoOpLogging : LoggingPort {
        override fun debug(
            tag: String,
            message: String,
        ) = Unit

        override fun info(
            tag: String,
            message: String,
        ) = Unit

        override fun warning(
            tag: String,
            message: String,
        ) = Unit

        override fun error(
            tag: String,
            message: String,
            throwable: Throwable?,
        ) = Unit

        override fun recordExceptionalFailure(
            tag: String,
            message: String,
            throwable: Throwable,
            correlationId: String?,
        ) = Unit
    }
}
