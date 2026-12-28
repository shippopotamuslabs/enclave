package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentContextReference
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopAgentConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnLifecycleEvent
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AgentEngineActionDriverTest {
    private val driver = AgentEngineActionDriver()

    @Test
    fun `FB-K-003 maps max model requests config to runtime config`() {
        val mapped =
            driver.mapConfigToFfi(
                AgentLoopAgentConfig(
                    toolResultBudgetRelaxedBytes = 65536uL,
                    preflightTokenThreshold = 150000u,
                    retentionWindowTokens = 16384u,
                    maxModelRequestsPerTurn = 4u,
                    enableLoopHooks = true,
                    enablePendingWorkGuard = true,
                ),
            )

        assertEquals(65536uL, mapped.toolResultBudgetRelaxedBytes)
        assertEquals(150000u, mapped.preflightTokenThreshold)
        assertEquals(16384u, mapped.retentionWindowTokens)
        assertEquals(4u, mapped.maxModelRequestsPerTurn)
        assertTrue(mapped.enableLoopHooks)
        assertTrue(mapped.enablePendingWorkGuard)
    }

    @Test
    fun `FB-K-004 call model then finished emits text and final finished`() =
        runTest {
            val host =
                RecordingHost(
                    responses =
                        listOf(
                            AgentModelTurnResult("done", emptyList(), AgentFinishReason.Stop),
                        ),
                    textChunks = listOf("done"),
                )

            val events =
                driver
                    .execute(
                        initialMessages = listOf(ChatMessage(Role.USER, "hello")),
                        actions = listOf(modelAction(), FfiAgentAction.Finished),
                        host = host,
                    ).toList()

            assertTrue(events.contains(AgentLoopEvent.TextToken("done")))
            assertEquals(AgentLoopEvent.Finished, events.last())
            assertEquals(1, host.submittedModelResponses)
        }

    @Test
    fun `FB-K-005 call model then failed emits final failed only`() =
        runTest {
            val host =
                RecordingHost(
                    responses = listOf(AgentModelTurnResult("partial", emptyList(), AgentFinishReason.MaxTokens)),
                )

            val events =
                driver
                    .execute(
                        initialMessages = listOf(ChatMessage(Role.USER, "hello")),
                        actions =
                            listOf(
                                modelAction(),
                                FfiAgentAction.Failed(AgentException.Internal("Model stopped before completion: max_tokens")),
                            ),
                        host = host,
                    ).toList()

            val failed = events.last() as AgentLoopEvent.Failed
            assertEquals("Model stopped before completion: max_tokens", failed.message)
            assertEquals(ChatInferenceFailureKind.AGENT_INTERNAL, failed.failureKind)
            val domainCause = failed.cause as AgentFailureException
            assertEquals(ChatInferenceFailureKind.AGENT_INTERNAL, domainCause.kind)
            assertEquals(AgentException.Internal::class.java, domainCause.cause?.javaClass)
            assertEquals(0, events.count { it == AgentLoopEvent.Finished })
        }

    @Test
    fun `AgentException toFailureKind maps variants narrowly`() {
        assertEquals(
            ChatInferenceFailureKind.PROMPT_TOO_LARGE,
            AgentException.CompactionFailed("pipeline", "ceiling").toFailureKind(),
        )
        assertEquals(
            ChatInferenceFailureKind.AGENT_INTERNAL,
            AgentException.CompactionFailed("summary", "io").toFailureKind(),
        )
        assertEquals(
            ChatInferenceFailureKind.TOKEN_LIMIT,
            AgentException.ModelStopped("max_tokens").toFailureKind(),
        )
        assertEquals(
            ChatInferenceFailureKind.MODEL_STOPPED,
            AgentException.ModelStopped("stop").toFailureKind(),
        )
        assertEquals(
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
            AgentException.GuardrailExceeded("model_api_retries_exhausted", null).toFailureKind(),
        )
        assertEquals(
            ChatInferenceFailureKind.AGENT_LIMIT,
            AgentException.GuardrailExceeded("max_tool_turns", null).toFailureKind(),
        )
        assertEquals(
            ChatInferenceFailureKind.AGENT_INTERNAL,
            AgentException.GuardrailExceeded("unexpected_guardrail", null).toFailureKind(),
        )
        assertEquals(
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            AgentException.ModelApiUnavailable("502", 3u).toFailureKind(),
        )
    }

    @Test
    fun `FB-K-006 multi callback sequence completes model tool model finished`() =
        runTest {
            val host =
                RecordingHost(
                    responses =
                        listOf(
                            AgentModelTurnResult(null, emptyList(), AgentFinishReason.ToolUse),
                            AgentModelTurnResult("done", emptyList(), AgentFinishReason.Stop),
                        ),
                    toolResults = listOf(AgentToolResult("call-1", """{"ok":true}""", truncated = false, softFailure = false)),
                )

            val events =
                driver
                    .execute(
                        initialMessages = listOf(ChatMessage(Role.USER, "search")),
                        actions =
                            listOf(
                                modelAction(),
                                FfiAgentAction.ExecuteTools(
                                    listOf(FfiToolCallRecord("call-1", "web_search", """{"query":"finish"}""", null)),
                                ),
                                modelAction(),
                                FfiAgentAction.Finished,
                            ),
                        host = host,
                    ).toList()

            assertEquals(2, host.submittedModelResponses)
            assertEquals(1, host.executedToolBatches)
            val started = events.filterIsInstance<AgentLoopEvent.ToolCallsStarted>().single()
            assertEquals(listOf("call-1"), started.calls.map { it.callId })
            val toolEvent = events.filterIsInstance<AgentLoopEvent.ToolCallFinished>().single()
            assertEquals("call-1", toolEvent.callId)
            assertEquals("web_search", toolEvent.toolName)
            assertEquals("""{"ok":true}""", toolEvent.resultJson)
            assertTrue(
                events.indexOf(started) < events.indexOf(toolEvent),
                "ToolCallsStarted must precede ToolCallFinished",
            )
            assertEquals(AgentLoopEvent.Finished, events.last())
        }

    @Test
    fun `FB-K-007 pending work continuation reaches host as second model request`() =
        runTest {
            val host =
                RecordingHost(
                    responses =
                        listOf(
                            AgentModelTurnResult("draft", emptyList(), AgentFinishReason.Stop),
                            AgentModelTurnResult("verified", emptyList(), AgentFinishReason.Stop),
                        ),
                )

            val events =
                driver
                    .execute(
                        initialMessages = listOf(ChatMessage(Role.USER, "ship")),
                        actions =
                            listOf(
                                modelAction(),
                                modelAction(
                                    messages =
                                        listOf(
                                            FfiAgentMessage(
                                                id = "pending-work-reminder-1",
                                                role = FfiAgentRole.SYSTEM,
                                                content = "Pending work remains: verify failing tests",
                                                metadataJson = "null",
                                            ),
                                        ),
                                ),
                                FfiAgentAction.Finished,
                            ),
                        host = host,
                    ).toList()

            assertEquals(2, host.submittedModelResponses)
            assertEquals(
                "Pending work remains: verify failing tests",
                host.receivedSessionMessages
                    .last()
                    .single()
                    .content,
            )
            assertEquals(AgentLoopEvent.Finished, events.last())
        }

    private fun modelAction(messages: List<FfiAgentMessage> = emptyList()): FfiAgentAction.CallModel =
        FfiAgentAction.CallModel(
            FfiModelRequest(
                sessionMessages = messages,
                systemPrompt = "sys",
                activeTools = emptyList(),
                allowToolCall = true,
                contextReferenceIds = emptyList(),
                cacheHints = emptyList(),
                providerContext =
                    FfiProviderContextSnapshot(
                        transcriptRevision = 0u,
                        sidecarGeneration = 0u,
                        sidecarByteLen = 0u,
                        compactionPassesThisTurn = 0u,
                        destructiveTiersThisTurn = 0u,
                        pressureRatioAtCallModelMillis = 0u,
                    ),
                retryAfterMs = null,
                modelRetryAttempt = null,
            ),
        )

    private class RecordingHost(
        private val responses: List<AgentModelTurnResult>,
        private val textChunks: List<String> = emptyList(),
        private val toolResults: List<AgentToolResult> = emptyList(),
    ) : AgentLoopHostCallbacks {
        var submittedModelResponses = 0
        var executedToolBatches = 0
        val receivedSessionMessages = mutableListOf<List<AgentLoopMessage>>()
        private var nextResponseIndex = 0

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
            textChunks.forEach { onTextToken(it) }
            submittedModelResponses += 1
            receivedSessionMessages += sessionMessages
            return responses[nextResponseIndex++]
        }

        override suspend fun executeTools(calls: List<AgentToolCall>): List<AgentToolResult> {
            executedToolBatches += 1
            return toolResults
        }
    }
}
