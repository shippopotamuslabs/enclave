package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.infrastructure.inference.openai.OpenAiWireJsonSerializer
import com.browntowndev.enclave.core.infrastructure.inference.openai.StreamedOpenAiResponse
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCacheDiagnosticsContext
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.emitInferenceExecutionOutcome
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.InferenceNetworkException
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.openai.models.chat.completions.ChatCompletionCreateParams
import kotlinx.coroutines.CancellationException

/** One OpenAI-SDK model turn: assemble the request, stream it, and record telemetry. */
internal class OpenAiSdkSingleTurn(
    private val host: OpenAiSingleTurnHost,
    private val promptCache: PromptCacheDiagnosticsPort,
    private val assembler: OpenAiChatRequestAssembler,
) {
    private val modelId get() = host.modelId
    private val provider get() = host.provider
    private val baseUrl get() = host.baseUrl
    private val loggingPort get() = host.loggingPort
    private val tag get() = host.tag
    private val telemetrySupport get() = host.telemetrySupport
    private val telemetryEventPort get() = host.telemetryEventPort

    suspend fun completeSingleTurn(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        options: GenerationOptions,
        // OpenAI SDK turns do not emit engine lifecycle events. The parameter stays
        // so the signature matches RustCompatibleInferenceService.completeSingleTurn.
        @Suppress("UnusedParameter") onLifecycleEvent: suspend (InferenceEvent) -> Unit,
    ): AgentModelTurnResult {
        val startedAtMs = System.currentTimeMillis()
        val resolvedModelId = options.modelId ?: modelId
        val inputs =
            TurnInputs(
                sessionMessages = sessionMessages,
                systemPrompt = systemPrompt,
                contextSidecars = contextSidecars,
                availableTools = availableTools,
                allowToolCall = allowToolCall,
                options = options,
            )
        try {
            val timing = telemetrySupport?.let { InferenceTurnTiming() }
            val captureContext = telemetrySupport?.captureContext(options)
            val prepared =
                assembler.prepare(
                    sessionMessages = sessionMessages,
                    systemPrompt = systemPrompt,
                    contextSidecars = contextSidecars,
                    availableTools = availableTools,
                    allowToolCall = allowToolCall,
                    options = options,
                )
            val response =
                streamResponsesFirst(
                    responseWireSegments = prepared.responseWireSegments,
                    requestModelId = prepared.requestModelId,
                    availableTools = availableTools,
                    options = options,
                    chatParams = prepared.chatParams,
                    emitEvent =
                        providerEventEmitter(
                            timing = timing,
                            onTextToken = onTextToken,
                            onThinkingToken = onThinkingToken,
                        ),
                )
            val toolCalls = response.toRawToolCalls()

            val telemetry =
                recordTurnDiagnosticsAndTelemetry(
                    inputs = inputs,
                    response = response,
                    prepared = prepared,
                    toolCalls = toolCalls,
                    timing = timing,
                    captureContext = captureContext,
                    resolvedModelId = resolvedModelId,
                )

            return toTurnResult(
                response = response,
                toolCalls = toolCalls,
                telemetry = telemetry,
            ).also {
                telemetryEventPort.emitInferenceExecutionOutcome(
                    startedAtMs = startedAtMs,
                    provider = provider,
                    modelId = resolvedModelId,
                    success = true,
                    tokenCount = response.outputTokens,
                    costUsd = response.costUsd,
                    inputTokens = response.inputTokens,
                    cacheReadInputTokens = response.cacheReadInputTokens,
                    baseUrl = baseUrl,
                    loggingPort = loggingPort,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportFailedTurn(e, startedAtMs, resolvedModelId)
        }
    }

    /** Forwards streamed chunks to the turn callbacks, marking first output for telemetry timing. */
    private fun providerEventEmitter(
        timing: InferenceTurnTiming?,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
    ): suspend (InferenceEvent) -> Unit = { event ->
        when (event) {
            is InferenceEvent.PartialResponse -> {
                timing?.markFirstOutput()
                onTextToken(event.chunk)
            }
            is InferenceEvent.Thinking -> {
                timing?.markFirstOutput()
                onThinkingToken(event.chunk)
            }
            else -> {}
        }
    }

    private fun StreamedOpenAiResponse.toRawToolCalls(): List<AgentRawToolCall> =
        functionCalls.mapIndexed { index, call ->
            AgentRawToolCall(
                id = providerToolCallIds.getOrElse(index) { "" },
                name = call.toolName,
                argumentsJson = call.argumentsJson,
            )
        }

    /** Static inputs of one turn, threaded into diagnostics/telemetry recording. */
    private data class TurnInputs(
        val sessionMessages: List<AgentLoopMessage>,
        val systemPrompt: String,
        val contextSidecars: String?,
        val availableTools: List<ToolDefinition>,
        val allowToolCall: Boolean,
        val options: GenerationOptions,
    )

    /** Logs prompt-cache diagnostics, then builds and records the turn telemetry row. */
    private fun recordTurnDiagnosticsAndTelemetry(
        inputs: TurnInputs,
        response: StreamedOpenAiResponse,
        prepared: PreparedOpenAiChatTurn,
        toolCalls: List<AgentRawToolCall>,
        timing: InferenceTurnTiming?,
        captureContext: InferenceTelemetrySupport.CaptureContext?,
        resolvedModelId: String,
    ): TurnTelemetry? {
        val diagnosticsContext =
            PromptCacheDiagnosticsContext(
                requestModelId = prepared.requestModelId,
                chatId = inputs.options.chatId,
                systemPrompt = inputs.systemPrompt,
                toolNames = inputs.availableTools.map { it.name },
                frozenSidecarCount = prepared.sidecarCaptureForDiagnostics.frozenOnWire.size,
                liveSidecarPresent = !inputs.contextSidecars.isNullOrBlank(),
                sessionMessageCount = inputs.sessionMessages.size,
            )
        promptCache.logPromptCacheDiagnostics(
            PromptCacheDiagnosticsPort.Turn(
                sequenceIndex = inputs.options.telemetrySequenceIndex,
                inputTokens = response.inputTokens,
                cacheReadInputTokens = response.cacheReadInputTokens,
                messages = prepared.messages,
                allowToolCall = inputs.allowToolCall,
                toolCalls = toolCalls,
                appendOnlyClears = prepared.appendOnlyClears,
                appendOnlyLastClearReason = prepared.appendOnlyLastClearReason,
                diagnosticsContext = diagnosticsContext,
                wireJsonBody = OpenAiWireJsonSerializer.serializeBody(prepared.chatParams._body()),
                sidecarCapture = prepared.sidecarCaptureForDiagnostics,
            ),
        )

        val telemetrySupportForTurn = telemetrySupport
        return if (telemetrySupportForTurn != null && timing != null && captureContext != null) {
            telemetrySupportForTurn
                .openAiTurnTelemetry(
                    context = captureContext,
                    providerLabel = telemetrySupportForTurn.providerLabel(provider),
                    modelId = resolvedModelId,
                    modelLabel = resolvedModelId,
                    timing = timing,
                    inputTokens = response.inputTokens,
                    outputTokens = response.outputTokens,
                    reasoningTokens = response.reasoningTokens,
                    cacheReadInputTokens = response.cacheReadInputTokens,
                    cacheWriteInputTokens = response.cacheWriteInputTokens,
                    costUsd = response.costUsd,
                    savedPricing = inputs.options.apiModelPricing,
                ).also { row ->
                    host.logTurnTelemetry(
                        row = row,
                        messages = prepared.messages,
                        allowToolCall = inputs.allowToolCall,
                        toolCalls = toolCalls,
                        appendOnlyClears = prepared.appendOnlyClears,
                    )
                }
        } else {
            null
        }
    }

    private fun toTurnResult(
        response: StreamedOpenAiResponse,
        toolCalls: List<AgentRawToolCall>,
        telemetry: TurnTelemetry?,
    ): AgentModelTurnResult {
        val bufferedText = response.assistantMessageText
        return AgentModelTurnResult(
            assistantText = bufferedText.takeIf { it.isNotBlank() },
            toolCalls = toolCalls,
            finishReason =
                if (toolCalls.isNotEmpty()) {
                    AgentFinishReason.ToolUse
                } else {
                    response.finishReason
                        ?.let { ProviderFinishReasonMapper.fromOpenAiChatStream(it, bufferedText).finishReason }
                        ?: AgentFinishReason.Stop
                },
            providerReasoningContent = response.providerReasoningContent,
            telemetry = telemetry,
        )
    }

    private suspend fun reportFailedTurn(
        error: Exception,
        startedAtMs: Long,
        resolvedModelId: String,
    ): Nothing =
        when (error) {
            is InferenceNetworkException ->
                reportNetworkFailure(error, startedAtMs, resolvedModelId)
            is java.io.IOException ->
                reportIoFailure(error, startedAtMs, resolvedModelId)
            else ->
                reportUnexpectedFailure(error, startedAtMs, resolvedModelId)
        }

    private suspend fun reportNetworkFailure(
        error: InferenceNetworkException,
        startedAtMs: Long,
        resolvedModelId: String,
    ): Nothing {
        telemetryEventPort.emitInferenceExecutionOutcome(
            startedAtMs = startedAtMs,
            provider = provider,
            modelId = resolvedModelId,
            success = false,
            severity = TelemetrySeverity.WARNING,
            errorType = OperationErrorType.NETWORK_OFFLINE,
            errorMessage = error.message,
            baseUrl = baseUrl,
            loggingPort = loggingPort,
        )
        throw error
    }

    private suspend fun reportIoFailure(
        error: java.io.IOException,
        startedAtMs: Long,
        resolvedModelId: String,
    ): Nothing {
        telemetryEventPort.emitInferenceExecutionOutcome(
            startedAtMs = startedAtMs,
            provider = provider,
            modelId = resolvedModelId,
            success = false,
            severity = TelemetrySeverity.WARNING,
            errorMessage = error.message,
            baseUrl = baseUrl,
            loggingPort = loggingPort,
        )
        throw InferenceNetworkException(
            provider = provider,
            message = error.message ?: "Connection error",
            cause = error,
        )
    }

    private suspend fun reportUnexpectedFailure(
        error: Exception,
        startedAtMs: Long,
        resolvedModelId: String,
    ): Nothing {
        telemetryEventPort.emitInferenceExecutionOutcome(
            startedAtMs = startedAtMs,
            provider = provider,
            modelId = resolvedModelId,
            success = false,
            severity = TelemetrySeverity.ERROR,
            errorMessage = error.message,
            baseUrl = baseUrl,
            loggingPort = loggingPort,
        )
        throw error
    }

    private suspend fun streamResponsesFirst(
        responseWireSegments: List<ResponseWireSegment>,
        requestModelId: String,
        availableTools: List<ToolDefinition>,
        options: GenerationOptions,
        chatParams: ChatCompletionCreateParams,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): StreamedOpenAiResponse {
        val responseParams =
            host.buildResponseParams(
                responseWireSegments = responseWireSegments,
                requestModelId = requestModelId,
                availableTools = availableTools,
                options = options,
            ) ?: return host.streamChatCompletions(params = chatParams, emitEvent = emitEvent)

        return try {
            host.streamResponses(
                params = responseParams,
                chatId = options.chatId,
                userMessageId = options.userMessageId,
                assistantMessageId = options.assistantMessageId,
                emitEvent = emitEvent,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (!host.shouldAllowChatCompletionsFallback(requestModelId)) {
                throw error
            }
            loggingPort.warning(
                tag,
                "Responses API failed; falling back to Chat Completions provider=$provider model=$requestModelId " +
                    "error=${error.message ?: error::class.java.simpleName}",
            )
            host.streamChatCompletions(params = chatParams, emitEvent = emitEvent)
        }
    }
}
