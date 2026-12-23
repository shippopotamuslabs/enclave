package com.browntowndev.enclave.core.infrastructure.inference.telemetry

import com.browntowndev.enclave.domain.util.SharedTextPatterns
import com.browntowndev.enclave.domain.util.shortSha256Hex
import com.openai.models.chat.completions.ChatCompletionAssistantMessageParam
import com.openai.models.chat.completions.ChatCompletionMessageParam
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam
import com.openai.models.chat.completions.ChatCompletionToolMessageParam
import com.openai.models.chat.completions.ChatCompletionUserMessageParam

/**
 * Hashes the portions of an OpenAI-compatible request that influence implicit
 * provider prompt-cache reuse (DeepSeek, OpenRouter sticky routes, xAI, OpenAI).
 *
 * Comparing snapshots across turns explains why cache hits drop — modeled after
 * Reasonix [PrefixShape] / [CompareShape].
 */
internal object PromptCachePrefixDiagnostics {
    const val PREFIX_BREAK_WINDOW_CHARS = 120

    data class PrefixBreakReport(
        val matchChars: Int,
        val newChars: Int,
        val matchPct: Int,
        val divergenceIndex: Int,
        val contextBefore: String,
        val oldSnippet: String,
        val newSnippet: String,
    )

    data class PrefixShape(
        val systemHash: String,
        val toolsHash: String,
        val wireHash: String,
        val frozenSidecarCount: Int,
        val liveSidecarPresent: Boolean,
        val wireMessageCount: Int,
        val toolCount: Int,
    )

    data class Comparison(
        val prefixChanged: Boolean,
        val changeReasons: List<String>,
        val current: PrefixShape,
        val previousWireHash: String?,
        val inputTokenDelta: Int?,
    )

    fun captureShape(
        systemPrompt: String,
        toolNames: List<String>,
        messages: List<ChatCompletionMessageParam>,
        frozenSidecarCount: Int,
        liveSidecarPresent: Boolean,
    ): PrefixShape =
        PrefixShape(
            systemHash = systemPrompt.shortSha256Hex(),
            toolsHash = toolNames.sorted().joinToString(",").shortSha256Hex(),
            wireHash = messages.toWireFingerprint().shortSha256Hex(),
            frozenSidecarCount = frozenSidecarCount,
            liveSidecarPresent = liveSidecarPresent,
            wireMessageCount = messages.size,
            toolCount = toolNames.size,
        )

    fun compare(
        previous: PrefixShape?,
        current: PrefixShape,
        previousInputTokens: Int?,
        currentInputTokens: Int?,
    ): Comparison {
        val reasons = mutableListOf<String>()
        previous?.let { reasons += shapeChangeReasons(previous = it, current = current) }
        val inputDelta =
            computeInputTokenDelta(
                previousInputTokens = previousInputTokens,
                currentInputTokens = currentInputTokens,
            )
        if (inputDelta != null && inputDelta < 0) {
            reasons += "input_shrunk"
        }
        return Comparison(
            prefixChanged = reasons.isNotEmpty(),
            changeReasons = reasons,
            current = current,
            previousWireHash = previous?.wireHash,
            inputTokenDelta = inputDelta,
        )
    }

    private fun shapeChangeReasons(
        previous: PrefixShape,
        current: PrefixShape,
    ): List<String> =
        listOfNotNull(
            if (previous.systemHash != current.systemHash) "system" else null,
            if (previous.toolsHash != current.toolsHash) "tools" else null,
            if (previous.wireHash != current.wireHash) "wire" else null,
            if (previous.frozenSidecarCount != current.frozenSidecarCount) "frozen_sidecar_count" else null,
            if (previous.liveSidecarPresent != current.liveSidecarPresent) "live_sidecar" else null,
        )

    private fun computeInputTokenDelta(
        previousInputTokens: Int?,
        currentInputTokens: Int?,
    ): Int? =
        if (previousInputTokens != null && currentInputTokens != null) {
            currentInputTokens - previousInputTokens
        } else {
            null
        }

    fun renderWireBody(
        systemPrompt: String,
        toolNames: List<String>,
        messages: List<ChatCompletionMessageParam>,
    ): String {
        val messageFingerprint = messages.toWireFingerprint()
        return buildString {
            append("TOOLS:")
            append(toolNames.joinToString(","))
            append('\n')
            append("S:")
            append(systemPrompt)
            if (messageFingerprint.isNotEmpty()) {
                append('\n')
                append(messageFingerprint)
            }
        }
    }

    fun computePrefixBreak(
        previousBody: String,
        newBody: String,
        windowChars: Int,
    ): PrefixBreakReport {
        var matchChars = 0
        val sharedLength = minOf(previousBody.length, newBody.length)
        while (matchChars < sharedLength && previousBody[matchChars] == newBody[matchChars]) {
            matchChars++
        }
        val divergenceIndex = matchChars
        val newChars = newBody.length
        val matchPct =
            if (newChars == 0) {
                100
            } else {
                (matchChars * 100) / newChars
            }
        val contextStart = (divergenceIndex - windowChars).coerceAtLeast(0)
        val contextBefore = previousBody.substring(contextStart, divergenceIndex)
        val halfWindow = windowChars / 2
        val oldStart = (divergenceIndex - halfWindow).coerceAtLeast(0)
        val oldEnd = (divergenceIndex + halfWindow).coerceAtMost(previousBody.length)
        val oldSnippet = previousBody.substring(oldStart, oldEnd)
        val newStart = (divergenceIndex - halfWindow).coerceAtLeast(0)
        val newEnd = (divergenceIndex + halfWindow).coerceAtMost(newBody.length)
        val newSnippet = newBody.substring(newStart, newEnd)
        return PrefixBreakReport(
            matchChars = matchChars,
            newChars = newChars,
            matchPct = matchPct,
            divergenceIndex = divergenceIndex,
            contextBefore = contextBefore,
            oldSnippet = oldSnippet,
            newSnippet = newSnippet,
        )
    }

    fun sanitizeForLog(text: String): String = text.replace(SharedTextPatterns.WHITESPACE_REGEX, " ").trim()

    fun formatWireHead(messages: List<ChatCompletionMessageParam>, maxMessages: Int = 4): String =
        messages
            .take(maxMessages)
            .joinToString(" | ") { param ->
                when {
                    param.isSystem() -> "sys(${param.asSystem().contentOrThrow().wireContentText().length})"
                    param.isUser() -> "user(${param.asUser().contentOrThrow().wireContentText().length})"
                    param.isAssistant() -> "asst"
                    param.isTool() -> "tool"
                    else -> "other"
                }
            }

    private fun List<ChatCompletionMessageParam>.toWireFingerprint(): String =
        joinToString("\n") { param ->
            when {
                param.isSystem() -> "S:${param.asSystem().contentOrThrow().wireContentText()}"
                param.isUser() -> "U:${param.asUser().contentOrThrow().wireContentText()}"
                param.isAssistant() -> {
                    val assistant = param.asAssistant()
                    val toolCallsText =
                        if (assistant.toolCalls().isPresent) {
                            assistant.toolCalls().get().joinToString { tc ->
                                val fn = tc.asFunction()
                                "${fn.idOrThrow()}:${fn.functionOrThrow().nameOrThrow()}:" +
                                    fn.functionOrThrow().argumentsOrThrow()
                            }
                        } else {
                            "no_tools"
                        }
                    val text =
                        if (assistant.content().isPresent) {
                            assistant.content().get().wireContentText()
                        } else {
                            ""
                        }
                    "A:text=$text;tools=$toolCallsText"
                }
                param.isTool() -> "T:${param.asTool().contentOrThrow().wireContentText()}#${param.asTool().toolCallIdOrThrow()}"
                else -> param.toString()
            }
        }

    private fun ChatCompletionSystemMessageParam.Content.wireContentText(): String =
        when {
            isText() -> asText()
            isArrayOfContentParts() -> asArrayOfContentParts().joinToString("|") { it.textOrThrow() }
            else -> "content_parts"
        }

    private fun ChatCompletionUserMessageParam.Content.wireContentText(): String =
        when {
            isText() -> asText()
            isArrayOfContentParts() ->
                asArrayOfContentParts().joinToString("|") { part ->
                    if (part.isText()) part.asText().textOrThrow() else "content_part"
                }
            else -> "content_parts"
        }

    private fun ChatCompletionAssistantMessageParam.Content.wireContentText(): String =
        when {
            isText() -> asText()
            isArrayOfContentParts() -> "content_parts"
            else -> "content_parts"
        }

    private fun ChatCompletionToolMessageParam.Content.wireContentText(): String =
        when {
            isText() -> asText()
            isArrayOfContentParts() -> asArrayOfContentParts().joinToString("|") { it.textOrThrow() }
            else -> "content_parts"
        }
}
