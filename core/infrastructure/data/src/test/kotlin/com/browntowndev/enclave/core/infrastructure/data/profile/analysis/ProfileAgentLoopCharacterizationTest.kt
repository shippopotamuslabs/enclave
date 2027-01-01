package com.browntowndev.enclave.core.infrastructure.data.profile.analysis

import com.browntowndev.enclave.core.testing.FakeProfileAnalysisInferencePort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("characterization")
class ProfileAgentLoopCharacterizationTest {
    private fun newLoop(
        turns: List<AgentModelTurnResult>,
        toolExecutor: FakeToolExecutor,
        requireRecordFinding: Boolean = true,
    ): ProfileAgentLoop {
        val inferencePort =
            FakeProfileAnalysisInferencePort().apply {
                completeTurnHandler = { callIndex -> turns[callIndex] }
            }
        return ProfileAgentLoop(
            inferencePort = inferencePort,
            config =
                ProfileAgentLoopConfig(
                    configId = ApiModelConfigurationId("config-1"),
                    systemPrompt = "system",
                    tools = emptyList(),
                    passName = "test",
                    requireRecordFinding = requireRecordFinding,
                ),
            toolExecutor = toolExecutor,
        )
    }

    private fun turn(toolName: String?): AgentModelTurnResult =
        AgentModelTurnResult(
            assistantText = null,
            toolCalls =
                if (toolName == null) {
                    emptyList()
                } else {
                    listOf(AgentRawToolCall(id = null, name = toolName, argumentsJson = "{}"))
                },
            finishReason = if (toolName == null) AgentFinishReason.Stop else AgentFinishReason.ToolUse,
        )

    @Test
    fun `tool calls execute in order and record finding suppresses nudge`() =
        runTest {
            val toolExecutor = FakeToolExecutor().apply { resultJson = """{"ok":true}""" }
            val loop =
                newLoop(
                    turns = listOf(turn("search"), turn("record_finding"), turn(null)),
                    toolExecutor = toolExecutor,
                )
            val messages = mutableListOf<AgentLoopMessage>()

            loop.run(messages)

            assertEquals(listOf("search", "record_finding"), toolExecutor.executedRequests.map { it.toolName })
            assertTrue(messages.any { it.content == "[Tool result: search]\n{\"ok\":true}" })
            assertTrue(messages.any { it.content == "[Tool result: record_finding]\n{\"ok\":true}" })
            assertTrue(messages.none { it.content.contains("not called") })
        }

    @Test
    fun `failing tool appends error result and loop continues`() =
        runTest {
            val toolExecutor =
                FakeToolExecutor().apply {
                    behavior = { request ->
                        if (request.toolName == "explode") {
                            throw RuntimeException("boom-${request.toolName}")
                        }
                        ToolExecutionResult(toolName = request.toolName, resultJson = "{}")
                    }
                }
            val loop =
                newLoop(
                    turns = listOf(turn("explode"), turn(null)),
                    toolExecutor = toolExecutor,
                    requireRecordFinding = false,
                )
            val messages = mutableListOf<AgentLoopMessage>()

            loop.run(messages)

            assertEquals(listOf("explode"), toolExecutor.executedRequests.map { it.toolName })
            assertTrue(messages.any { it.content.startsWith("[Tool result: explode]") && it.content.contains("boom-explode") })
        }
}
