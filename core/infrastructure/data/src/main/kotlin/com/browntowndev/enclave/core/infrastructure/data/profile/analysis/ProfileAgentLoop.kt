package com.browntowndev.enclave.core.infrastructure.data.profile.analysis

import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.profile.ProfileAnalysisInferencePort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
private data class LoopErrorResult(
    val status: String = "error",
    val message: String,
)

class ProfileAgentLoopConfig(
    val configId: ApiModelConfigurationId,
    val systemPrompt: String,
    val tools: List<ToolDefinition>,
    val passName: String,
    val requireRecordFinding: Boolean = true,
)

class ProfileAgentLoop(
    private val inferencePort: ProfileAnalysisInferencePort,
    private val config: ProfileAgentLoopConfig,
    private val toolExecutor: ToolExecutorPort,
) {
    private val configId: ApiModelConfigurationId get() = config.configId
    private val systemPrompt: String get() = config.systemPrompt
    private val tools: List<ToolDefinition> get() = config.tools
    private val passName: String get() = config.passName
    private val requireRecordFinding: Boolean get() = config.requireRecordFinding
    suspend fun run(messages: MutableList<AgentLoopMessage>) {
        var steps = 0
        var recordFindingCalled = false
        var nudges = 0
        DebugLog.d(TAG, "[$passName] starting loop")
        while (steps < MAX_STEPS) {
            val turnResult = completeTurnOrStop(steps = steps, messages = messages)
            appendAssistantMessage(messages, turnResult.assistantText ?: "")

            val toolCallNames = turnResult.toolCalls.map { it.name }
            DebugLog.d(TAG, "[$passName] step=${steps + 1} finishReason=${turnResult.finishReason} tools=$toolCallNames")

            val wantsToStop = wantsToStop(turnResult)
            val shouldNudge =
                shouldNudge(wantsToStop = wantsToStop, recordFindingCalled = recordFindingCalled, nudges = nudges)

            steps++

            when {
                shouldNudge -> {
                    nudges++
                    DebugLog.d(TAG, "[$passName] nudge $nudges/$MAX_NUDGES — $RECORD_FINDING_TOOL not yet called")
                    appendNudgeMessage(messages)
                }
                wantsToStop -> {
                    DebugLog.d(TAG, "[$passName] loop finished at step=$steps")
                    break
                }
                else -> {
                    recordFindingCalled =
                        executeToolCalls(
                            turnResult = turnResult,
                            messages = messages,
                            recordFindingCalled = recordFindingCalled,
                        )
                }
            }
        }

        if (steps >= MAX_STEPS) {
            DebugLog.w(TAG, "[$passName] reached MAX_STEPS=$MAX_STEPS without stop signal — pass may be incomplete")
        }
    }

    private suspend fun completeTurnOrStop(
        steps: Int,
        messages: MutableList<AgentLoopMessage>,
    ): AgentModelTurnResult =
        suspendRunCatching {
            inferencePort.completeTurn(
                configId = configId,
                messages = messages.toList(),
                systemPrompt = systemPrompt,
                tools = tools,
            )
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            DebugLog.e(TAG, "[$passName] completeTurn failed at step $steps — stopping loop. cause=${e.message}", e)
            STOP_RESULT
        }

    private fun appendAssistantMessage(
        messages: MutableList<AgentLoopMessage>,
        content: String,
    ) {
        messages.add(
            AgentLoopMessage(
                id = UUID.randomUUID().toString(),
                role = Role.ASSISTANT,
                content = content,
            ),
        )
    }

    private fun appendNudgeMessage(messages: MutableList<AgentLoopMessage>) {
        messages.add(
            AgentLoopMessage(
                id = UUID.randomUUID().toString(),
                role = Role.USER,
                content = NUDGE_MESSAGE,
            ),
        )
    }

    private fun wantsToStop(turnResult: AgentModelTurnResult): Boolean =
        turnResult.toolCalls.isEmpty() || turnResult.finishReason is AgentFinishReason.Stop

    private fun shouldNudge(
        wantsToStop: Boolean,
        recordFindingCalled: Boolean,
        nudges: Int,
    ): Boolean = requireRecordFinding && wantsToStop && !recordFindingCalled && nudges < MAX_NUDGES

    private suspend fun executeToolCalls(
        turnResult: AgentModelTurnResult,
        messages: MutableList<AgentLoopMessage>,
        recordFindingCalled: Boolean,
    ): Boolean {
        var called = recordFindingCalled
        for (call in turnResult.toolCalls) {
            if (call.name == RECORD_FINDING_TOOL) called = true
            messages.add(executeToolCall(call))
        }
        return called
    }

    private suspend fun executeToolCall(call: AgentRawToolCall): AgentLoopMessage {
        val request =
            ToolCallRequest(
                toolName = call.name,
                argumentsJson = call.argumentsJson,
                provider = "profile_analysis",
                modelType = ModelType.MAIN,
            )
        val toolResult =
            suspendRunCatching { toolExecutor.execute(request) }.getOrElse {
                DebugLog.e(TAG, "[$passName] tool execution failed: ${call.name}", it)
                ToolExecutionResult(
                    toolName = call.name,
                    resultJson = Json.encodeToString(LoopErrorResult(message = it.message ?: "Unknown error")),
                )
            }

        return AgentLoopMessage(
            id = UUID.randomUUID().toString(),
            role = Role.USER,
            content = "[Tool result: ${call.name}]\n${toolResult.resultJson}",
        )
    }

    companion object {
        private const val TAG = "ProfileAgentLoop"
        const val MAX_STEPS = 50
        private const val MAX_NUDGES = 3
        private const val RECORD_FINDING_TOOL = "record_finding"
        private const val NUDGE_MESSAGE =
            "You have not called $RECORD_FINDING_TOOL yet. " +
                "This is mandatory before finishing this pass. " +
                "Call $RECORD_FINDING_TOOL with your findings now."
        private val STOP_RESULT =
            AgentModelTurnResult(
                assistantText = null,
                toolCalls = emptyList(),
                finishReason = AgentFinishReason.Stop,
            )
    }
}
