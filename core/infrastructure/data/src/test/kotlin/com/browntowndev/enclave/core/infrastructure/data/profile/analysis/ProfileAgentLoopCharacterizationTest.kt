package com.browntowndev.enclave.core.infrastructure.data.profile.analysis

import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.profile.ProfileAnalysisInferencePort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("characterization")
class ProfileAgentLoopCharacterizationTest {
    private class FakeInferencePort(
        private val turns: ArrayDeque<AgentModelTurnResult>,
    ) : ProfileAnalysisInferencePort {
        override suspend fun completeTurn(
            configId: ApiModelConfigurationId,
            messages: List<AgentLoopMessage>,
            systemPrompt: String,
            tools: List<ToolDefinition>,
            onTextToken: suspend (String) -> Unit,
        ): AgentModelTurnResult = turns.removeFirst()

        override suspend fun getContextWindowTokens(configId: ApiModelConfigurationId): Int = 4096
    }

    private class FakeToolExecutor(
        private val failingTools: Set<String> = emptySet(),
    ) : ToolExecutorPort {
        val executed = mutableListOf<String>()

        override suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
            executed += request.toolName
            if (request.toolName in failingTools) throw RuntimeException("boom-${request.toolName}")
            return ToolExecutionResult(toolName = request.toolName, resultJson = """{"ok":true}""")
        }
    }

    private fun newLoop(
        turns: List<AgentModelTurnResult>,
        toolExecutor: FakeToolExecutor,
        requireRecordFinding: Boolean = true,
    ): ProfileAgentLoop =
        ProfileAgentLoop(
            inferencePort = FakeInferencePort(ArrayDeque(turns)),
            configId = ApiModelConfigurationId("config-1"),
            systemPrompt = "system",
            tools = emptyList(),
            toolExecutor = toolExecutor,
            loggingPort = FakeLoggingPort(),
            passName = "test",
            requireRecordFinding = requireRecordFinding,
        )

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
            val toolExecutor = FakeToolExecutor()
            val loop =
                newLoop(
                    turns = listOf(turn("search"), turn("record_finding"), turn(null)),
                    toolExecutor = toolExecutor,
                )
            val messages = mutableListOf<AgentLoopMessage>()

            loop.run(messages)

            assertEquals(listOf("search", "record_finding"), toolExecutor.executed)
            assertTrue(messages.any { it.content == "[Tool result: search]\n{\"ok\":true}" })
            assertTrue(messages.any { it.content == "[Tool result: record_finding]\n{\"ok\":true}" })
            assertTrue(messages.none { it.content.contains("not called") })
        }

    @Test
    fun `failing tool appends error result and loop continues`() =
        runTest {
            val toolExecutor = FakeToolExecutor(failingTools = setOf("explode"))
            val loop =
                newLoop(
                    turns = listOf(turn("explode"), turn(null)),
                    toolExecutor = toolExecutor,
                    requireRecordFinding = false,
                )
            val messages = mutableListOf<AgentLoopMessage>()

            loop.run(messages)

            assertEquals(listOf("explode"), toolExecutor.executed)
            assertTrue(messages.any { it.content.startsWith("[Tool result: explode]") && it.content.contains("boom-explode") })
        }
}
