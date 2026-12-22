package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.ConversationResponse
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase.SegmentKind
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.TokenCounts
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.estimateLiteRtPromptTokens
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.estimateTokenCount
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.resolveLiteRtInputTelemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ProducerScope

private const val TAG = "LiteRtInferenceService"

internal class LiteRtTurnState {
    var isThinking = false
    val accumulatedThought = StringBuilder()
    val accumulatedText = StringBuilder()
    var buffer = ""

    fun resetForRetry() {
        isThinking = false
        accumulatedThought.clear()
        accumulatedText.clear()
        buffer = ""
    }
}

internal class LiteRtTurnRunner(
    private val conversationManager: ConversationManagerPort,
    private val processThinkingTokens: ProcessThinkingTokensUseCase,
    private val loggingPort: LoggingPort,
    private val telemetrySupport: InferenceTelemetrySupport?,
) {
    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal suspend fun attemptLiteRtInference(
        scope: ProducerScope<InferenceEvent>,
        prompt: String,
        options: GenerationOptions,
        targetModelType: ModelType,
        state: LiteRtTurnState,
        retryOnFail: Boolean,
    ) {
        val captureContext = telemetrySupport?.captureContext(options)
        try {
            runLiteRtConversationTurn(
                scope = scope,
                prompt = prompt,
                options = options,
                targetModelType = targetModelType,
                state = state,
                captureContext = captureContext,
            )
        } catch (e: CancellationException) {
            // Native cancelProcess() and coroutine cancellation both surface as
            // CancellationException on JVM. Emit Finished for UI cleanup; rethrow
            // for structured concurrency. Do not call cancelProcess() here — that
            // would bump the epoch and break a newer in-flight request.
            loggingPort.info(
                TAG,
                "LiteRT inference cancelled for modelType=$targetModelType\n${e.stackTraceToString()}",
            )
            scope.send(InferenceEvent.Finished(targetModelType))
            throw e
        } catch (e: Exception) {
            if (retryOnFail) {
                loggingPort.warning(TAG, "LiteRT inference failed; resetting engine and retrying once", e)
                resetLiteRtEngineForRetry()
                state.resetForRetry()
                attemptLiteRtInference(
                    scope = scope,
                    prompt = prompt,
                    options = options,
                    targetModelType = targetModelType,
                    state = state,
                    retryOnFail = false,
                )
            } else {
                scope.send(InferenceEvent.Error(e, targetModelType))
            }
        }
    }

    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal suspend fun runLiteRtConversationTurn(
        scope: ProducerScope<InferenceEvent>,
        prompt: String,
        options: GenerationOptions,
        targetModelType: ModelType,
        state: LiteRtTurnState,
        captureContext: InferenceTelemetrySupport.CaptureContext?,
    ) {
        val conversation =
            conversationManager.getConversation(targetModelType, options) {
                scope.send(InferenceEvent.EngineLoading(targetModelType))
            }
        scope.send(InferenceEvent.Processing(targetModelType))

        if (BuildConfig.DEBUG) {
            loggingPort.debug(
                TAG,
                "Sending prompt promptChars=${prompt.length} modelType=$targetModelType",
            )
        }

        val timing = telemetrySupport?.let { InferenceTurnTiming() }
        conversation.sendMessageAsync(prompt, options).collect { response ->
            handleConversationResponse(
                scope = scope,
                response = response,
                state = state,
                timing = timing,
                targetModelType = targetModelType,
            )
        }
        flushRemainingBuffer(
            scope = scope,
            state = state,
            targetModelType = targetModelType,
        )
        emitLiteRtTurnTelemetry(
            scope = scope,
            conversation = conversation,
            state = state,
            prompt = prompt,
            options = options,
            timing = timing,
            captureContext = captureContext,
            targetModelType = targetModelType,
        )
        scope.send(InferenceEvent.Finished(targetModelType))
    }

    internal suspend fun resetLiteRtEngineForRetry() {
        try {
            conversationManager.closeEngine()
        } catch (e: CancellationException) {
            throw e
        } catch (teardownError: Throwable) {
            loggingPort.warning(TAG, "Failed to close engine during inference reset", teardownError)
        }
    }

    internal suspend fun handleConversationResponse(
        scope: ProducerScope<InferenceEvent>,
        response: ConversationResponse,
        state: LiteRtTurnState,
        timing: InferenceTurnTiming?,
        targetModelType: ModelType,
    ) {
        if (response.thought.isNotEmpty()) {
            timing?.markFirstOutput()
            state.accumulatedThought.append(response.thought)
            scope.send(InferenceEvent.Thinking(response.thought, targetModelType))
        }
        if (response.text.isNotEmpty()) {
            handleResponseText(
                scope = scope,
                text = response.text,
                state = state,
                timing = timing,
                targetModelType = targetModelType,
            )
        }
    }

    internal suspend fun handleResponseText(
        scope: ProducerScope<InferenceEvent>,
        text: String,
        state: LiteRtTurnState,
        timing: InferenceTurnTiming?,
        targetModelType: ModelType,
    ) {
        val processState = processThinkingTokens(state.buffer, text, state.isThinking)
        state.buffer = processState.buffer
        state.isThinking = processState.isThinking
        processState.emittedSegments.forEach { segment ->
            emitProcessedSegment(
                scope = scope,
                segment = segment,
                state = state,
                timing = timing,
                targetModelType = targetModelType,
            )
        }
    }

    internal suspend fun emitProcessedSegment(
        scope: ProducerScope<InferenceEvent>,
        segment: ProcessThinkingTokensUseCase.EmittedSegment,
        state: LiteRtTurnState,
        timing: InferenceTurnTiming?,
        targetModelType: ModelType,
    ) {
        when (segment.kind) {
            SegmentKind.THINKING -> {
                timing?.markFirstOutput()
                state.accumulatedThought.append(segment.text)
                scope.send(InferenceEvent.Thinking(segment.text, targetModelType))
            }
            SegmentKind.VISIBLE -> {
                timing?.markFirstOutput()
                state.accumulatedText.append(segment.text)
                scope.send(InferenceEvent.PartialResponse(segment.text, targetModelType))
            }
        }
    }

    internal suspend fun flushRemainingBuffer(
        scope: ProducerScope<InferenceEvent>,
        state: LiteRtTurnState,
        targetModelType: ModelType,
    ) {
        if (state.buffer.isEmpty()) return
        if (state.isThinking) {
            state.accumulatedThought.append(state.buffer)
            scope.send(InferenceEvent.Thinking(state.buffer, targetModelType))
        } else {
            state.accumulatedText.append(state.buffer)
            scope.send(InferenceEvent.PartialResponse(state.buffer, targetModelType))
        }
    }

    // ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal suspend fun emitLiteRtTurnTelemetry(
        scope: ProducerScope<InferenceEvent>,
        conversation: OnDeviceConversationPort,
        state: LiteRtTurnState,
        prompt: String,
        options: GenerationOptions,
        timing: InferenceTurnTiming?,
        captureContext: InferenceTelemetrySupport.CaptureContext?,
        targetModelType: ModelType,
    ) {
        val benchmark = conversation.benchmarkInfo()
        val outputTokens =
            benchmark?.lastDecodeTokenCount?.takeIf { it > 0 }
                ?: estimateTokenCount(state.accumulatedText)
        val reasoningTokens = estimateTokenCount(state.accumulatedThought)
        val telemetryContext = conversationManager.telemetryContext()
        val estimatedPromptTokens =
            estimateLiteRtPromptTokens(
                history = telemetryContext.history,
                currentPrompt = prompt,
                systemPrompt = telemetryContext.systemPrompt,
                options = options,
            )
        val inputTelemetry =
            resolveLiteRtInputTelemetry(
                benchmarkPrefillTokens = benchmark?.lastPrefillTokenCount,
                estimatedTotalPromptTokens = estimatedPromptTokens,
            )
        val telemetry =
            if (telemetrySupport != null && timing != null && captureContext != null) {
                telemetrySupport.localTurnTelemetry(
                    context = captureContext,
                    providerLabel = "LiteRT",
                    modelLabel = options.modelId ?: "local",
                    timing = timing,
                    tokens =
                        TokenCounts(
                            outputTokens = outputTokens,
                            inputTokens = inputTelemetry.inputTokens,
                            cacheReadInputTokens = inputTelemetry.cacheReadInputTokens,
                            reasoningTokens = reasoningTokens,
                        ),
                )
            } else {
                null
            }
        telemetrySupport?.emitCaptured(telemetry, targetModelType) { event -> scope.send(event) }
    }
}
