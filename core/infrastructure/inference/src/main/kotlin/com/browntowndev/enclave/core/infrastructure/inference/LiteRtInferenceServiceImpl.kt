package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.ConversationResponse
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase.SegmentKind
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.TokenCounts
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.estimateLiteRtPromptTokens
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.estimateTokenCount
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.resolveLiteRtInputTelemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatMessage as DomainChatMessage
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolExecutionEvent
import com.browntowndev.enclave.domain.util.WebSearchResultParser
import com.browntowndev.enclave.domain.util.malformedReasonOrNull
import com.browntowndev.enclave.domain.util.parsedOrNull
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

class LiteRtInferenceServiceImpl
    @Inject
    constructor(
        private val conversationManager: ConversationManagerPort,
        private val processThinkingTokens: ProcessThinkingTokensUseCase,
        private val toolExecutionEventPort: ToolExecutionEventPort,
        private val modelType: ModelType,
        private val loggingPort: LoggingPort,
        private val telemetrySupport: InferenceTelemetrySupport? = null,
    ) : LlmInferencePort {
        companion object {
            private const val TAG = "LiteRtInferenceService"
        }

        override fun sendPrompt(
            prompt: String,
            closeConversation: Boolean,
        ): Flow<InferenceEvent> = sendPrompt(prompt, GenerationOptions(reasoningBudget = 0, modelType = modelType), closeConversation)

        override suspend fun closeSession() {
            conversationManager.closeConversation()
            conversationManager.closeEngine()
        }

        override suspend fun setHistory(messages: List<DomainChatMessage>) {
            conversationManager.setHistory(messages)
        }

        override fun sendPrompt(
            prompt: String,
            options: GenerationOptions,
            closeConversation: Boolean,
        ): Flow<InferenceEvent> =
            channelFlow {
                val requestId = conversationManager.beginGenerationRequest()
                val targetModelType = options.modelType ?: ModelType.FAST
                val state = LiteRtTurnState()
                val eventJob =
                    forwardToolExecutionEvents(
                        scope = this,
                        options = options,
                        targetModelType = targetModelType,
                    )
                try {
                    attemptLiteRtInference(
                        scope = this,
                        prompt = prompt,
                        options = options,
                        targetModelType = targetModelType,
                        state = state,
                        retryOnFail = true,
                    )
                } finally {
                    eventJob.cancel()
                    conversationManager.endGenerationRequest(requestId)
                    if (closeConversation) {
                        conversationManager.closeConversation()
                    }
                }
            }.flowOn(Dispatchers.Default)

        private class LiteRtTurnState {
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

        private fun forwardToolExecutionEvents(
            scope: ProducerScope<InferenceEvent>,
            options: GenerationOptions,
            targetModelType: ModelType,
        ): Job =
            scope.launch {
                toolExecutionEventPort.events
                    .filterIsInstance<ToolExecutionEvent.Finished>()
                    .collect { event ->
                        handleFinishedToolEvent(
                            scope = scope,
                            event = event,
                            options = options,
                            targetModelType = targetModelType,
                        )
                    }
            }

        private suspend fun handleFinishedToolEvent(
            scope: ProducerScope<InferenceEvent>,
            event: ToolExecutionEvent.Finished,
            options: GenerationOptions,
            targetModelType: ModelType,
        ) {
            if (options.chatId != null && event.chatId != options.chatId) return
            if (options.userMessageId != null && event.userMessageId != options.userMessageId) return
            val resultJson = event.resultJson
            if (resultJson.isNullOrEmpty()) return
            val assistantMessageId = options.assistantMessageId ?: return
            emitWebSearchToolEvent(
                scope = scope,
                assistantMessageId = assistantMessageId,
                resultJson = resultJson,
                targetModelType = targetModelType,
            )
            emitMediaToolEvent(
                scope = scope,
                resultJson = resultJson,
                targetModelType = targetModelType,
            )
        }

        private suspend fun emitWebSearchToolEvent(
            scope: ProducerScope<InferenceEvent>,
            assistantMessageId: MessageId,
            resultJson: String,
            targetModelType: ModelType,
        ) {
            val webSearchOutcome = WebSearchResultParser.parse(assistantMessageId, resultJson)
            webSearchOutcome.parsedOrNull()?.let { sources ->
                val validSources =
                    sources.filter { it.url.isNotEmpty() && it.title.isNotEmpty() }
                if (validSources.isNotEmpty()) {
                    scope.send(InferenceEvent.WebSearchResults(validSources, targetModelType))
                }
            }
            webSearchOutcome.malformedReasonOrNull()?.let { reason ->
                loggingPort.warning(
                    TAG,
                    "web search result malformed reason=$reason",
                )
            }
        }

        private suspend fun emitMediaToolEvent(
            scope: ProducerScope<InferenceEvent>,
            resultJson: String,
            targetModelType: ModelType,
        ) {
            val mediaOutcome =
                com.browntowndev.enclave.domain.util.MediaResultParser.parse(resultJson)
            mediaOutcome.parsedOrNull()?.let { mediaResult ->
                if (mediaResult.uris.isNotEmpty()) {
                    scope.send(
                        InferenceEvent.Media(
                            mediaUris = mediaResult.uris,
                            mediaIds = mediaResult.ids,
                            mediaTypes = mediaResult.types,
                            prompts = mediaResult.prompts,
                            modelType = targetModelType,
                        ),
                    )
                }
            }
            mediaOutcome.malformedReasonOrNull()?.let { reason ->
                loggingPort.warning(
                    TAG,
                    "media result malformed reason=$reason",
                )
            }
        }

        private suspend fun attemptLiteRtInference(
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

        private suspend fun runLiteRtConversationTurn(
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

        private suspend fun resetLiteRtEngineForRetry() {
            try {
                conversationManager.closeEngine()
            } catch (e: CancellationException) {
                throw e
            } catch (teardownError: Throwable) {
                loggingPort.warning(TAG, "Failed to close engine during inference reset", teardownError)
            }
        }

        private suspend fun handleConversationResponse(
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

        private suspend fun handleResponseText(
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

        private suspend fun emitProcessedSegment(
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

        private suspend fun flushRemainingBuffer(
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

        private suspend fun emitLiteRtTurnTelemetry(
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
