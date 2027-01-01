package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.util.ContextWindowPlanner
import com.browntowndev.enclave.domain.util.JTokkitTokenCounter
import com.browntowndev.enclave.domain.util.NativeToolResultFormatter
import com.browntowndev.enclave.domain.util.ToolContextBudget
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

internal data class LocalToolResultDecision(
    val finalResult: String,
    val shouldTrackTransientToolResult: Boolean,
    val contextFull: Boolean,
    val totalTokens: Int,
    val hasErrorPayload: Boolean,
)

/** System prompt + history + model threaded through local tool-result evaluation (ENC-936 grouping). */
internal data class PromptTokenContext(
    val systemPrompt: String,
    val history: List<ChatMessage>,
    val modelId: String?,
)

internal object LocalToolResultPolicy {
    fun buildContextWindowExceededToolError(toolName: String): String =
        @Suppress("MaxLineLength")
        """{"error":"tool_execution_failed","tool":"${escapeJson(
            toolName,
        )}","exception":"IllegalStateException","message":"${escapeJson(CONTEXT_WINDOW_EXCEEDED_MESSAGE)}"}"""

    fun evaluate(
        rawResultJson: String,
        contextWindowTokens: Int,
        promptContext: PromptTokenContext,
        transientToolResultTokens: Int,
        resultJsonLooksSoftFailure: (String) -> Boolean = { it.hasTopLevelErrorField() },
    ): LocalToolResultDecision {
        val tokenCounter = JTokkitTokenCounter
        val modelId = promptContext.modelId
        val systemPromptTokens =
            ToolContextBudget.countSystemPromptTokens(promptContext.systemPrompt, modelId, tokenCounter)
        val historyTokens = ToolContextBudget.countHistoryTokens(promptContext.history, modelId, tokenCounter)
        val estimatedUsedTokens = systemPromptTokens + historyTokens + transientToolResultTokens

        val resultJson =
            NativeToolResultFormatter.truncateToolResult(
                NativeToolResultFormatter.TruncateInput(
                    resultJson = rawResultJson,
                    contextWindowTokens = contextWindowTokens,
                    estimatedUsedTokens = estimatedUsedTokens,
                    bufferTokens = ContextWindowPlanner.LOCAL_TOOL_RESULT_BUFFER_TOKENS,
                    tokenCounter = tokenCounter,
                    modelId = modelId,
                ),
            )
        val hasErrorPayload = resultJsonLooksSoftFailure(resultJson)

        val evaluation =
            ToolContextBudget.evaluate(
                ToolContextBudget.EvaluationInput(
                    contextWindowTokens = contextWindowTokens,
                    systemPromptTokens = systemPromptTokens,
                    historyTokens = historyTokens,
                    transientToolResultTokens = transientToolResultTokens,
                    options = GenerationOptions(reasoningBudget = 0),
                    modelId = modelId,
                    tokenCounter = tokenCounter,
                ),
            )

        val finalResult =
            if (evaluation.contextFull) {
                resultJson + "\n${ContextWindowPlanner.STOP_TOOLS_WARNING}"
            } else {
                resultJson
            }

        return LocalToolResultDecision(
            finalResult = finalResult,
            shouldTrackTransientToolResult = !hasErrorPayload,
            contextFull = evaluation.contextFull,
            totalTokens = evaluation.totalTokens,
            hasErrorPayload = hasErrorPayload,
        )
    }

    private const val CONTEXT_WINDOW_EXCEEDED_MESSAGE =
        "Context window exceeded: Model was warned to stop calling tools but continued. Try simplifying your request."

    private fun String.hasTopLevelErrorField(): Boolean =
        runCatching {
            Json.parseToJsonElement(this).jsonObject.containsKey("error")
        }.getOrElse {
            false
        }
}
