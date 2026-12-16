package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCacheDiagnosticsContext
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCachePrefixDiagnostics
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCacheSidecarDiagnostics
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.openai.models.chat.completions.ChatCompletionMessageParam

/** Prompt-cache diagnostic log for one OpenAI-SDK service instance. */
internal class OpenAiPromptCacheLog(
    private val loggingPort: LoggingPort,
    private val tag: String,
    private val promptCacheDiagnosticsEnabled: () -> Boolean,
    private val logProviderExtras: (PromptCacheDiagnosticsContext) -> Unit,
) {

    /** Per-turn inputs for [logPromptCacheDiagnostics]; the scalars travel together from the single call site. */
    data class Turn(
        val sequenceIndex: Int,
        val inputTokens: Int?,
        val cacheReadInputTokens: Int?,
        val messages: List<ChatCompletionMessageParam>,
        val allowToolCall: Boolean,
        val toolCalls: List<AgentRawToolCall>,
        val appendOnlyClears: Int,
        val appendOnlyLastClearReason: String?,
        val diagnosticsContext: PromptCacheDiagnosticsContext,
        val wireJsonBody: String,
        val sidecarCapture: PromptCacheSidecarDiagnostics.SidecarWireCapture,
    )

    private data class PromptCacheDiagnosticsState(
        val shape: PromptCachePrefixDiagnostics.PrefixShape,
        val inputTokens: Int?,
        val body: String,
        val wireJsonBody: String,
        val sidecarManifest: PromptCacheSidecarDiagnostics.SidecarManifest,
    )

    private val promptCacheDiagnosticsState = mutableMapOf<String, PromptCacheDiagnosticsState>()

    fun clear() {
        promptCacheDiagnosticsState.clear()
    }

    fun logPromptCacheDiagnostics(turn: Turn) {
        val sequenceIndex = turn.sequenceIndex
        val inputTokens = turn.inputTokens
        val cacheReadInputTokens = turn.cacheReadInputTokens
        val messages = turn.messages
        val allowToolCall = turn.allowToolCall
        val toolCalls = turn.toolCalls
        val appendOnlyClears = turn.appendOnlyClears
        val appendOnlyLastClearReason = turn.appendOnlyLastClearReason
        val diagnosticsContext = turn.diagnosticsContext
        val wireJsonBody = turn.wireJsonBody
        val sidecarCapture = turn.sidecarCapture
        if (!promptCacheDiagnosticsEnabled()) {
            return
        }
        val stateKey = openAiChatStateKey(diagnosticsContext.chatId)
        val currentShape =
            PromptCachePrefixDiagnostics.captureShape(
                systemPrompt = diagnosticsContext.systemPrompt,
                toolNames = diagnosticsContext.toolNames,
                messages = messages,
                frozenSidecarCount = diagnosticsContext.frozenSidecarCount,
                liveSidecarPresent = diagnosticsContext.liveSidecarPresent,
            )
        val currentBody =
            PromptCachePrefixDiagnostics.renderWireBody(
                systemPrompt = diagnosticsContext.systemPrompt,
                toolNames = diagnosticsContext.toolNames,
                messages = messages,
            )
        val previous = promptCacheDiagnosticsState[stateKey]
        val sidecarManifest =
            PromptCacheSidecarDiagnostics.captureFrom(
                frozenOnWire = sidecarCapture.frozenOnWire,
                liveSidecarText = sidecarCapture.liveSidecarText,
                preRetrievalSidecarText = sidecarCapture.preRetrievalSidecarText,
                tailInsertIndex = sidecarCapture.tailInsertIndex,
                mappedBodySize = sidecarCapture.mappedBodySize,
                frozenAfterFreezeCount = sidecarCapture.frozenAfterFreezeCount,
                stableSystemPrompt = diagnosticsContext.systemPrompt,
                messages = messages,
            )
        val sidecarDelta = PromptCacheSidecarDiagnostics.diff(previous?.sidecarManifest, sidecarManifest)
        val systemJsonSpans = PromptCacheSidecarDiagnostics.extractSystemJsonSpans(wireJsonBody)
        loggingPort.debug(
            tag,
            "PROMPT_CACHE_SIDECAR seq=$sequenceIndex chat=$stateKey " +
                PromptCacheSidecarDiagnostics.formatManifest(sidecarManifest),
        )
        sidecarDelta?.let { delta ->
            loggingPort.debug(
                tag,
                "PROMPT_CACHE_SIDECAR_DELTA seq=$sequenceIndex chat=$stateKey " +
                    PromptCacheSidecarDiagnostics.formatDelta(delta),
            )
        }
        loggingPort.debug(
            tag,
            "PROMPT_CACHE_SIDECAR_JSON seq=$sequenceIndex chat=$stateKey " +
                PromptCacheSidecarDiagnostics.formatBlock0(wireJsonBody) +
                " sysSpans=" +
                systemJsonSpans.joinToString("|") { span ->
                    "@${span.roleCharOffset}:${span.contentHash.take(8)}(len=${span.contentLength})"
                },
        )
        previous?.wireJsonBody?.let { previousJson ->
            loggingPort.debug(
                tag,
                "PROMPT_CACHE_SIDECAR_JSON_DELTA seq=$sequenceIndex chat=$stateKey " +
                    PromptCacheSidecarDiagnostics.formatEarlyJsonBreak(previousJson, wireJsonBody) +
                    " sysJsonDelta=" +
                    PromptCacheSidecarDiagnostics.diffSystemJsonSpans(
                        previous = PromptCacheSidecarDiagnostics.extractSystemJsonSpans(previousJson),
                        current = systemJsonSpans,
                    ),
            )
        }
        val comparison =
            PromptCachePrefixDiagnostics.compare(
                previous = previous?.shape,
                current = currentShape,
                previousInputTokens = previous?.inputTokens,
                currentInputTokens = inputTokens,
            )
        previous?.body?.let { previousBody ->
            val breakReport =
                PromptCachePrefixDiagnostics.computePrefixBreak(
                    previousBody = previousBody,
                    newBody = currentBody,
                    windowChars = PromptCachePrefixDiagnostics.PREFIX_BREAK_WINDOW_CHARS,
                )
            loggingPort.debug(
                tag,
                "PROMPT_CACHE_BREAK seq=$sequenceIndex chat=$stateKey " +
                    "match=${breakReport.matchChars}/${breakReport.newChars} (${breakReport.matchPct}%) " +
                    "prevLen=${previousBody.length}",
            )
        }
        previous?.wireJsonBody?.let { previousJson ->
            val jsonBreakReport =
                PromptCachePrefixDiagnostics.computePrefixBreak(
                    previousBody = previousJson,
                    newBody = wireJsonBody,
                    windowChars = PromptCachePrefixDiagnostics.PREFIX_BREAK_WINDOW_CHARS,
                )
            loggingPort.debug(
                tag,
                "PROMPT_CACHE_JSON_BREAK seq=$sequenceIndex chat=$stateKey " +
                    "match=${jsonBreakReport.matchChars}/${jsonBreakReport.newChars} (${jsonBreakReport.matchPct}%) " +
                    "prevLen=${previousJson.length}",
            )
        }
        promptCacheDiagnosticsState[stateKey] =
            PromptCacheDiagnosticsState(
                shape = currentShape,
                inputTokens = inputTokens,
                body = currentBody,
                wireJsonBody = wireJsonBody,
                sidecarManifest = sidecarManifest,
            )
        val cacheRead = cacheReadInputTokens ?: 0
        val input = inputTokens ?: 0
        val hitPct = if (input > 0) (cacheRead * 100) / input else 0
        val wireHead = PromptCachePrefixDiagnostics.formatWireHead(messages)
        val reasons =
            if (comparison.changeReasons.isEmpty()) {
                "none"
            } else {
                comparison.changeReasons.joinToString("+")
            }
        loggingPort.debug(
            tag,
            "PROMPT_CACHE seq=$sequenceIndex chat=$stateKey model=${diagnosticsContext.requestModelId} " +
                "allowToolCall=$allowToolCall toolCalls=${toolCalls.size} " +
                "sessionMsgs=${diagnosticsContext.sessionMessageCount} wireMsgs=${messages.size} " +
                "tools=${currentShape.toolCount} frozenOnWire=${sidecarCapture.frozenOnWire.size} " +
                "frozenAfterFreeze=${sidecarCapture.frozenAfterFreezeCount} " +
                "liveSidecar=${currentShape.liveSidecarPresent} appendOnlyClears=$appendOnlyClears " +
                "appendOnlyLastClear=${appendOnlyLastClearReason ?: "none"} " +
                "input=$input cacheRead=$cacheRead hitPct=$hitPct " +
                "inputDelta=${comparison.inputTokenDelta ?: "n/a"} prefixChanged=${comparison.prefixChanged} " +
                "reasons=$reasons wireHash=${currentShape.wireHash} " +
                "prevWireHash=${comparison.previousWireHash ?: "n/a"} " +
                "systemHash=${currentShape.systemHash} toolsHash=${currentShape.toolsHash} " +
                "wireHead=[$wireHead]",
        )
        logProviderExtras(diagnosticsContext)
    }
}
