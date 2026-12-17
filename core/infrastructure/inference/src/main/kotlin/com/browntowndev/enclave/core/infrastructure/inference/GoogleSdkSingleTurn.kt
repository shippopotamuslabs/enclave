package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContextFactory
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.SessionIndexVolatilePlacement
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ensureAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.toAppendOnlySyncMessages
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.toToolsFingerprint
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.emitInferenceExecutionOutcome
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.InferenceNetworkException
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.fasterxml.jackson.databind.ObjectMapper
import kotlinx.coroutines.CancellationException

/** One Google-SDK model turn: map the session, stream it, and record telemetry. */
internal class GoogleSdkSingleTurn(
    private val host: GoogleSingleTurnHost,
) {
    private companion object {
        const val TAG = "GoogleInferenceService"
        const val PROVIDER = "GOOGLE"
        val TOOL_ARGUMENT_JSON_MAPPER = ObjectMapper()
    }

    private val sdkClient get() = host.sdkClient
    private val modelId get() = host.modelId
    private val modelType get() = host.modelType
    private val baseUrl get() = host.baseUrl
    private val loggingPort get() = host.loggingPort
    private val toolEnvelopeParserPort get() = host.toolEnvelopeParserPort
    private val telemetrySupport get() = host.telemetrySupport
    private val telemetryEventPort get() = host.telemetryEventPort
    private val decryptBytes get() = host.decryptBytes
    private val promptCacheSession get() = host.promptCacheSession
    private var appendOnlyContext: ProviderAppendOnlyContext?
        get() = host.appendOnlyContext
        set(value) {
            host.appendOnlyContext = value
        }
    private var activeToolNames: List<String>
        get() = host.activeToolNames
        set(value) {
            host.activeToolNames = value
        }

    @Suppress("CyclomaticComplexMethod", "ThrowsCount", "UnusedParameter")
    suspend fun completeSingleTurn(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        options: GenerationOptions,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
    ): AgentModelTurnResult {
        val startedAtMs = System.currentTimeMillis()
        try {
            loggingPort.debug(TAG, "completeSingleTurn provider=$PROVIDER model=$modelId modelType=$modelType")
            activeToolNames = options.toolCatalog.map { it.name }
            val timing =
                telemetrySupport?.let {
                    com.browntowndev.enclave.core.infrastructure.inference.telemetry
                        .InferenceTurnTiming()
                }
            val captureContext = telemetrySupport?.captureContext(options)
            val stableHistory = sessionMessages.dropLast(1)

            appendOnlyContext =
                ProviderAppendOnlyContextFactory.ensureAppendOnlyContext(
                    current = appendOnlyContext,
                    onLogCleared = { reason ->
                        loggingPort.warning(TAG, "Append-only message log cleared: $reason")
                    },
                )
            val appendOnly = requireNotNull(appendOnlyContext)
            appendOnly.ensureStablePrefix(
                systemPrompt = systemPrompt,
                toolsFingerprint = availableTools.toToolsFingerprint(),
            )
            appendOnly.syncMessages(
                sessionMessages.toAppendOnlySyncMessages(),
                transcriptRevision = options.transcriptRevision,
            )
            val wireSidecar = appendOnly.resolveContextSidecarsForWire(contextSidecars)
            val lastUserIndex = GoogleAgentLoopContentMapper.lastNonToolResultUserIndex(sessionMessages)

            val activeCacheName =
                promptCacheSession.ensureCacheForStablePrefix(
                    systemPrompt = systemPrompt,
                    stableHistory = stableHistory,
                    availableTools = availableTools,
                    mapToContent = { msg ->
                        val index = sessionMessages.indexOfFirst { it.id == msg.id }
                        GoogleAgentLoopContentMapper.mapMessage(
                            message = msg,
                            index = index,
                            lastUserIndex = -1,
                            imageUris = emptyList(),
                            sidecarMarkers = SessionIndexVolatilePlacement.sidecarMarkersForSessionIndex(
                                sessionIndex = index,
                                frozenSidecars = appendOnly.frozenSidecarsForWireReplay(),
                                preRetrievalSidecar = null,
                                preRetrievalInsertIndex = null,
                                liveSidecar = wireSidecar,
                                tailInsertIndex = lastUserIndex.coerceAtLeast(0),
                            ),
                        )
                    },
                )

            val deltaHistory = promptCacheSession.deltaHistory(stableHistory)
            val request = GoogleRequestMapper.mapSessionToGenerateContent(
                sessionMessages = sessionMessages,
                systemPrompt = systemPrompt,
                availableTools = availableTools,
                allowToolCall = allowToolCall,
                options = options,
                appendOnly = appendOnly,
                wireSidecar = wireSidecar,
                activeCacheName = activeCacheName,
                deltaHistory = deltaHistory,
                decryptBytes = decryptBytes,
            )

            val response =
                sdkClient.generateContentStream(
                    modelId = modelId,
                    contents = request.contents,
                    config = request.config,
                    allowToolCall = allowToolCall,
                    emitEvent = { event ->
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
                    },
                )

            val toolCalls =
                response.functionCall?.let { fc ->
                    val name = fc.name().orElse(null) ?: return@let null
                    val argsJson =
                        toolEnvelopeParserPort
                            .coerceProviderArguments(
                                toolName = name,
                                argsJson = TOOL_ARGUMENT_JSON_MAPPER.writeValueAsString(fc.args().orElse(emptyMap())),
                                toolNames = activeToolNames,
                            ).argumentsJson
                    listOf(AgentRawToolCall(id = "", name = name, argumentsJson = argsJson))
                } ?: emptyList()

            val assistantTextParts = mutableListOf<String>()
            response.assistantContent?.parts()?.orElse(null)?.forEach { part ->
                if (!part.thought().orElse(false)) {
                    part.text().ifPresent { assistantTextParts.add(it) }
                }
            }
            val assistantText = assistantTextParts.joinToString("").takeIf { it.isNotBlank() }

            val outputTokenEstimate =
                assistantText
                    ?.takeIf { it.isNotBlank() }
                    ?.let { text -> (text.length / 4).coerceAtLeast(1) }
            val support = telemetrySupport
            val telemetry =
                if (support != null && timing != null && captureContext != null) {
                    support.openAiTurnTelemetry(
                        context = captureContext,
                        providerLabel = "Google",
                        modelId = modelId,
                        modelLabel = modelId,
                        timing = timing,
                        inputTokens = response.promptTokens,
                        outputTokens = response.completionTokens,
                        reasoningTokens = response.thoughtsTokens,
                        cacheReadInputTokens = response.cachedContentTokens,
                        costUsd = null,
                        savedPricing = options.apiModelPricing,
                    )
                } else {
                    null
                }

            if (wireSidecar != null) {
                appendOnly.endTurnFreezeSidecar(
                    sidecarText = wireSidecar.text,
                    markerId = wireSidecar.markerId,
                    mappedInsertIndex = lastUserIndex.coerceAtLeast(0),
                )
            }

            return AgentModelTurnResult(
                assistantText = assistantText,
                toolCalls = toolCalls,
                finishReason =
                    googleFinishReason(
                        toolCalls = toolCalls,
                        finishReason = response.finishReason,
                        assistantText = assistantText,
                    ),
                telemetry = telemetry,
            ).also {
                telemetryEventPort.emitInferenceExecutionOutcome(
                    startedAtMs = startedAtMs,
                    provider = "Google",
                    modelId = modelId,
                    success = true,
                    tokenCount = response.completionTokens ?: outputTokenEstimate,
                    baseUrl = baseUrl,
                    loggingPort = loggingPort,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InferenceNetworkException) {
            telemetryEventPort.emitInferenceExecutionOutcome(
                startedAtMs = startedAtMs,
                provider = "Google",
                modelId = modelId,
                success = false,
                severity = TelemetrySeverity.WARNING,
                errorType = OperationErrorType.NETWORK_OFFLINE,
                errorMessage = e.message,
                baseUrl = baseUrl,
                loggingPort = loggingPort,
            )
            throw e
        } catch (e: java.io.IOException) {
            telemetryEventPort.emitInferenceExecutionOutcome(
                startedAtMs = startedAtMs,
                provider = "Google",
                modelId = modelId,
                success = false,
                severity = TelemetrySeverity.WARNING,
                errorMessage = e.message,
                baseUrl = baseUrl,
                loggingPort = loggingPort,
            )
            throw InferenceNetworkException(
                provider = PROVIDER,
                message = e.message ?: "Connection error",
                cause = e,
            )
        } catch (e: Exception) {
            telemetryEventPort.emitInferenceExecutionOutcome(
                startedAtMs = startedAtMs,
                provider = "Google",
                modelId = modelId,
                success = false,
                severity = TelemetrySeverity.ERROR,
                errorMessage = e.message,
                baseUrl = baseUrl,
                loggingPort = loggingPort,
            )
            throw e
        }
    }

    private fun googleFinishReason(
        toolCalls: List<AgentRawToolCall>,
        finishReason: String?,
        assistantText: String?,
    ): AgentFinishReason {
        if (toolCalls.isNotEmpty()) {
            return AgentFinishReason.ToolUse
        }
        return finishReason
            ?.let { ProviderFinishReasonMapper.fromGoogle(it, assistantText.orEmpty()).finishReason }
            ?: AgentFinishReason.Stop
    }
}
