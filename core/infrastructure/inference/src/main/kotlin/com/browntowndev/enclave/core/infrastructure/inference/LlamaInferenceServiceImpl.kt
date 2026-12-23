package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import com.browntowndev.enclave.domain.model.inference.GenerationEvent
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.LlamaModelConfig
import com.browntowndev.enclave.domain.model.inference.LlamaSamplingConfig
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.media.EncryptedMediaFileFormat
import com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase.SegmentKind
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.estimateTokenCount
import com.browntowndev.enclave.core.infrastructure.inference.wire.AgentLoopRowKind
import com.browntowndev.enclave.core.infrastructure.inference.wire.classify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import javax.inject.Inject
import com.browntowndev.enclave.domain.model.chat.ChatMessage as DomainChatMessage
import java.util.concurrent.CancellationException as JavaCancellationException

/**
 * Implementation of LlmInferencePort using llama.cpp via JNI.
 * Bridges the llama.cpp GenerationEvent to the domain's InferenceEvent.
 * Resolves the active model from [LocalModelPort] at runtime, eliminating
 * the need for explicit configure() calls at provision time.
 */
@Suppress("LargeClass")
class LlamaInferenceServiceImpl
    @Inject
    constructor(
        private val sessionManager: LlamaChatSessionManager,
        private val processThinkingTokens: ProcessThinkingTokensUseCase,
        private val loggingPort: LoggingPort,
        private val localModelRepository: LocalModelPort,
        private val activeModelProvider: ActiveModelProviderPort,
        private val files: LlamaInferenceFiles,
        private val modelType: ModelType,
        private val toolEnvelopeParserPort: ToolEnvelopeParserPort,
        @Suppress("UnusedPrivateProperty") // Injected for mutation tests; streaming holdback lives in core/agent.
        private val toolStreamGatePort: ToolStreamGatePort,
        private val telemetrySupport: InferenceTelemetrySupport? = null,
        private val modelIntegrityVerifier: ModelFileIntegrityVerifierPort,
    ) : RustCompatibleInferenceService {
        companion object {
            private const val TAG = "LlamaInferenceService"
            private const val DEFAULT_TEMPERATURE = 0.7f
            private const val DEFAULT_TOP_P = 0.9f
            private const val MISMATCH_LOG_PREVIEW_LENGTH = 80
        }

        private val mutex = Mutex()
        private var currentSignature: SessionSignature? = null
        private var history: List<DomainChatMessage> = emptyList()
        private var kvRawTranscript: List<AgentLoopMessage> = emptyList()
        private var kvTranscriptAsSent: List<DomainChatMessage> = emptyList()
        private var kvSystemPrompt: String? = null
        private var kvTranscriptRevision: Long? = null
        private var kvContinuationValid = false
        private var isInitialized = false

        /**
         * Ensures the engine is loaded with the current model from registry.
         * If the model or config has changed since last load, tears down and reloads.
         */
        private suspend fun ensureModelLoaded(
            modelType: ModelType,
            options: GenerationOptions,
            onLoading: suspend () -> Unit = {},
        ) {
            val resolved = resolveActiveLocalAsset(modelType)
            val newSignature =
                buildSessionSignature(
                    asset = resolved.asset,
                    configId = resolved.configId,
                    activeConfig = resolved.activeConfig,
                    options = options,
                    defaultTemperature = DEFAULT_TEMPERATURE,
                    defaultTopP = DEFAULT_TOP_P,
                )
            mutex.withLock {
                if (isInitialized && currentSignature == newSignature) {
                    // Only update history if the model/options haven't changed
                    sessionManager.setHistory(history)
                    return@withLock
                }
                reloadLlamaEngineLocked(
                    asset = resolved.asset,
                    activeConfig = resolved.activeConfig,
                    signature = newSignature,
                    options = options,
                    onLoading = onLoading,
                )
            }
        }

        private data class ResolvedLlamaAsset(
            val configId: LocalModelConfigurationId,
            val activeConfig: ActiveModelConfiguration,
            val asset: LocalModelAsset,
        )

        private suspend fun resolveActiveLocalAsset(modelType: ModelType): ResolvedLlamaAsset {
            val activeConfig =
                activeModelProvider.getActiveConfiguration(modelType)
                    ?: failResolveActiveLocalAsset("No active configuration for $modelType")

            if (!activeConfig.isLocal) {
                @Suppress("MaxLineLength")
                failResolveActiveLocalAsset(
                    "LlamaInferenceService cannot run API models. ModelType $modelType is mapped to an API configuration.",
                )
            }

            val configId = activeConfig.id as LocalModelConfigurationId
            val asset =
                localModelRepository.getAssetByConfigId(configId)
                    ?: failResolveActiveLocalAsset(
                        "No registered asset for config ${activeConfig.id}. Download a model first.",
                    )
            return ResolvedLlamaAsset(
                configId = configId,
                activeConfig = activeConfig,
                asset = asset,
            )
        }

        private fun failResolveActiveLocalAsset(message: String): Nothing = throw IllegalStateException(message)

        private suspend fun reloadLlamaEngineLocked(
            asset: LocalModelAsset,
            activeConfig: ActiveModelConfiguration,
            signature: SessionSignature,
            options: GenerationOptions,
            onLoading: suspend () -> Unit,
        ) {
            // Model, config, options, or history changed - need to reinitialize
            invalidateKvContinuation()
            onLoading()
            sessionManager.shutdown()
            isInitialized = false
            val modelPath = files.modelPath(asset.metadata.localFileName)
            modelIntegrityVerifier.verifyFile(
                filePath = modelPath,
                expectedSha256 = asset.metadata.sha256,
                expectedSizeInBytes = asset.metadata.sizeInBytes,
            )
            val mmprojPath = asset.metadata.mmprojLocalFileName?.let(files::modelPath)
            requireMmprojCompanionIfNeeded(
                options = options,
                asset = asset,
                mmprojPath = mmprojPath,
            )
            if (mmprojPath != null) {
                modelIntegrityVerifier.verifyFile(
                    filePath = mmprojPath,
                    expectedSha256 = asset.metadata.mmprojSha256.orEmpty(),
                    expectedSizeInBytes = asset.metadata.mmprojSizeInBytes,
                )
            }
            val systemPrompt = activeConfig.systemPrompt ?: "You are a helpful assistant."
            val samplingConfig =
                buildSamplingConfig(
                    activeConfig = activeConfig,
                    signature = signature,
                )
            sessionManager.initializeEngine(
                LlamaModelConfig(
                    modelPath = modelPath,
                    mmprojPath = mmprojPath,
                    systemPrompt = systemPrompt,
                    sampling = samplingConfig,
                ),
            )

            // History arrives pre-compacted from ChatHistoryRehydrator; no FIFO trimming needed.
            sessionManager.setHistory(history)
            sessionManager.startNewConversation()
            isInitialized = true
            currentSignature = signature
        }

        override fun sendPrompt(
            prompt: String,
            closeConversation: Boolean,
        ): Flow<InferenceEvent> = sendPrompt(prompt, GenerationOptions(reasoningBudget = 0, modelType = modelType), closeConversation)

        override suspend fun closeSession() {
            // Constitutional Fix: remove runBlocking.
            mutex.withLock {
                invalidateKvContinuation()
                try {
                    sessionManager.shutdown()
                    isInitialized = false
                    currentSignature = null
                } catch (e: Exception) {
                    loggingPort.warning(TAG, "Error shutting down session", e)
                }
            }
        }

        /**
         * Clear the conversation but keep the model loaded.
         * Used between pipeline steps to avoid reloading the model.
         */
        suspend fun clearConversation() {
            // Constitutional Fix: remove runBlocking.
            mutex.withLock {
                invalidateKvContinuation()
                try {
                    sessionManager.clearConversation()
                } catch (e: Exception) {
                    loggingPort.warning(TAG, "Error clearing conversation", e)
                }
            }
        }

        override suspend fun setHistory(messages: List<DomainChatMessage>) {
            mutex.withLock {
                if (this.history != messages) {
                    this.history = messages.toList()
                    // Session will be reloaded on next sendPrompt due to signature change
                }
            }
        }

        override suspend fun completeSingleTurn(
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
            val targetModelType = options.modelType ?: modelType
            if (options.imageUris.isNotEmpty()) {
                loggingPort.warning(TAG, "Images are not supported in Llama agent loop turns; imageUris will be ignored")
            }
            val revision = options.transcriptRevision
            // Ids and metadata are session-local; only role+content affect the rendered prompt.
            val prefixMismatchIndex =
                findPrefixMismatchIndex(
                    sessionMessages = sessionMessages,
                    storedTranscript = kvRawTranscript,
                )
            val continuation =
                isKvContinuationValid(
                    revision = revision,
                    systemPrompt = systemPrompt,
                    sessionMessages = sessionMessages,
                    prefixMismatchIndex = prefixMismatchIndex,
                    continuationValid = kvContinuationValid,
                    storedRevision = kvTranscriptRevision,
                    storedSystemPrompt = kvSystemPrompt,
                    storedTranscriptSize = kvRawTranscript.size,
                )
            if (!continuation) {
                logKvContinuationDecision(
                    revision = revision,
                    systemPrompt = systemPrompt,
                    sessionMessages = sessionMessages,
                    prefixMismatchIndex = prefixMismatchIndex,
                )
            }
            val newMessages =
                if (continuation) {
                    sessionMessages.drop(kvRawTranscript.size).map(::toLlamaDomainMessage)
                } else {
                    sessionMessages.map(::toLlamaDomainMessage)
                }
            val newMessagesAsSent = injectSidecarIntoLastUserMessage(newMessages, contextSidecars)
            val historyPlan =
                resolveTurnHistoryPlan(
                    continuation = continuation,
                    newMessagesAsSent = newMessagesAsSent,
                    priorTranscriptAsSent = kvTranscriptAsSent,
                )
            val domainHistory = historyPlan.domainHistory
            val prevMessageCount = historyPlan.prevMessageCount
            val turnOptions =
                options.copy(
                    toolingEnabled = allowToolCall && availableTools.isNotEmpty(),
                    activeTools = availableTools,
                    systemPrompt = systemPrompt.ifBlank { options.systemPrompt },
                )

            mutex.withLock {
                history = domainHistory
            }
            try {
                ensureModelLoaded(targetModelType, turnOptions) {
                    onLifecycleEvent(InferenceEvent.EngineLoading(targetModelType))
                }
                val nativeContinuation = continuation && kvContinuationValid
                val nativePrevMessageCount = if (nativeContinuation) prevMessageCount else 0
                onLifecycleEvent(InferenceEvent.Processing(targetModelType))
                sessionManager.setHistory(domainHistory)

                val timing = telemetrySupport?.let { InferenceTurnTiming() }
                val captureContext = telemetrySupport?.captureContext(turnOptions)
                val buffered =
                    streamBufferedGeneration(
                        events =
                            sessionManager.streamAssistantResponseWithOptions(
                                options = turnOptions,
                                continuation = nativeContinuation,
                                prevMessageCount = nativePrevMessageCount,
                            ),
                        targetModelType = targetModelType,
                        emitVisible = true,
                        timing = timing,
                        emitEvent = { event ->
                            forwardBufferedLlamaEvent(
                                event = event,
                                onTextToken = onTextToken,
                                onThinkingToken = onThinkingToken,
                            )
                        },
                    )
                val rawText = buffered.fullText
                val telemetry =
                    buildLlamaTurnTelemetry(
                        buffered = buffered,
                        rawText = rawText,
                        turnOptions = turnOptions,
                        timing = timing,
                        captureContext = captureContext,
                        telemetrySupport = telemetrySupport,
                    )
                mutex.withLock {
                    kvRawTranscript = sessionMessages.toList()
                    kvTranscriptAsSent = domainHistory.toList()
                    kvSystemPrompt = systemPrompt
                    kvTranscriptRevision = revision
                    kvContinuationValid = true
                }
                return AgentModelTurnResult(
                    assistantText = rawText.takeIf { it.isNotBlank() },
                    toolCalls = emptyList(),
                    finishReason = AgentFinishReason.Stop,
                    telemetry = telemetry,
                )
            } catch (e: CancellationException) {
                invalidateKvContinuation()
                throw e
            } catch (e: JavaCancellationException) {
                invalidateKvContinuation()
                throw e
            } catch (e: Exception) {
                invalidateKvContinuation()
                throw e
            }
        }

        private fun logKvContinuationDecision(
            revision: Long?,
            systemPrompt: String,
            sessionMessages: List<AgentLoopMessage>,
            prefixMismatchIndex: Int,
        ) {
            val mismatchDetail =
                describePrefixMismatch(
                    sessionMessages = sessionMessages,
                    storedTranscript = kvRawTranscript,
                    prefixMismatchIndex = prefixMismatchIndex,
                    previewLength = MISMATCH_LOG_PREVIEW_LENGTH,
                )
            loggingPort.debug(
                TAG,
                "kv_continuation=false valid=$kvContinuationValid" +
                    " revisionMatch=${revision == kvTranscriptRevision}" +
                    " (rev=$revision stored=$kvTranscriptRevision)" +
                    " systemPromptMatch=${systemPrompt == kvSystemPrompt}" +
                    " sizeOk=${sessionMessages.size > kvRawTranscript.size}" +
                    " (new=${sessionMessages.size} stored=${kvRawTranscript.size})" +
                    mismatchDetail,
            )
        }

        @Suppress("UnusedParameter")
        internal fun clearAppendOnlyOnRustCompactionBoundary(revisionAfter: Long? = null) {
            invalidateKvContinuation()
        }

        override fun sendPrompt(
            prompt: String,
            options: GenerationOptions,
            closeConversation: Boolean,
        ): Flow<InferenceEvent> =
            channelFlow {
                // Get model type from options (we'll need to add it to GenerationOptions)
                val targetModelType = options.modelType ?: ModelType.FAST
                val imageUrisToProcess =
                    truncateLlamaImageUris(
                        options = options,
                        loggingPort = loggingPort,
                        tag = TAG,
                    )

                // Downscale images and save them to temporary files for the JNI engine
                val processedOptions =
                    downscaleLlamaImages(
                        options = options,
                        imageUrisToProcess = imageUrisToProcess,
                    )
                val producerScope: ProducerScope<InferenceEvent> = this
                if (
                    !prepareLlamaEngine(
                        scope = producerScope,
                        targetModelType = targetModelType,
                        processedOptions = processedOptions,
                    )
                ) {
                    return@channelFlow
                }

                val streamState = LlamaPromptStreamState()

                try {
                    sessionManager.sendUserMessage(prompt)

                    // Use options-aware streaming instead of mutating samplingConfig
                    sessionManager.streamAssistantResponseWithOptions(processedOptions).collect { event ->
                        when (event) {
                            is GenerationEvent.Token ->
                                handleLlamaTokenEvent(
                                    scope = producerScope,
                                    event = event,
                                    state = streamState,
                                    targetModelType = targetModelType,
                                )
                            is GenerationEvent.Completed ->
                                handleLlamaCompletedEvent(
                                    scope = producerScope,
                                    state = streamState,
                                    targetModelType = targetModelType,
                                )
                            is GenerationEvent.Error -> {
                                producerScope.send(InferenceEvent.Error(event.throwable, targetModelType))
                            }
                        }
                    }

                    if (closeConversation) {
                        sessionManager.clearConversation()
                    }
                } catch (e: CancellationException) {
                    loggingPort.debug(TAG, "sendPrompt cancelled targetModelType=$targetModelType")
                    producerScope.send(InferenceEvent.Finished(targetModelType))
                    throw e
                } catch (e: Exception) {
                    producerScope.send(InferenceEvent.Error(e, targetModelType))
                } finally {
                    stopLlamaGenerationQuietly(
                        sessionManager = sessionManager,
                        loggingPort = loggingPort,
                        tag = TAG,
                    )
                    cleanupLlamaTempImages(
                        options = options,
                        processedOptions = processedOptions,
                    )
                }
            }.flowOn(Dispatchers.Default)

        private class LlamaPromptStreamState {
            var isThinking = false
            var buffer = ""
        }

        private suspend fun downscaleLlamaImages(
            options: GenerationOptions,
            imageUrisToProcess: List<String>,
        ): GenerationOptions {
            if (imageUrisToProcess.isEmpty()) return options
            val createdTempFiles = mutableListOf<File>()
            val downscaledUris =
                imageUrisToProcess.map { uri ->
                    downscaleSingleLlamaImage(
                        uri = uri,
                        createdTempFiles = createdTempFiles,
                    )
                }
            return options.copy(imageUris = downscaledUris)
        }

        private suspend fun downscaleSingleLlamaImage(
            uri: String,
            createdTempFiles: MutableList<File>,
        ): String =
            try {
                val tempPath = files.downscaleImage(uri)
                createdTempFiles += File(tempPath)
                "file://$tempPath"
            } catch (e: CancellationException) {
                throw e
            } catch (e: EncryptedMediaUnavailableException) {
                failClosedOnEncryptedImage(uri, e, createdTempFiles)
            } catch (e: Exception) {
                // ENC-356 F2: never hand an encrypted-at-rest source to
                // the native engine via the raw-path fallback. Legacy
                // plaintext/content:// decode failures keep the fallback.
                if (isEncryptedAtRest(uri)) {
                    failClosedOnEncryptedImage(uri, e, createdTempFiles)
                }
                loggingPort.warning(TAG, "Failed to downscale image $uri", e)
                uri // fallback to original if it fails
            }

        private suspend fun prepareLlamaEngine(
            scope: ProducerScope<InferenceEvent>,
            targetModelType: ModelType,
            processedOptions: GenerationOptions,
        ): Boolean =
            try {
                mutex.withLock { invalidateKvContinuation() }
                ensureModelLoaded(targetModelType, processedOptions) {
                    scope.send(InferenceEvent.EngineLoading(targetModelType))
                }
                scope.send(InferenceEvent.Processing(targetModelType))
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: JavaCancellationException) {
                throw e
            } catch (e: Exception) {
                scope.send(InferenceEvent.Error(e, targetModelType))
                false
            }

        private suspend fun handleLlamaTokenEvent(
            scope: ProducerScope<InferenceEvent>,
            event: GenerationEvent.Token,
            state: LlamaPromptStreamState,
            targetModelType: ModelType,
        ) {
            val processState =
                processThinkingTokens(
                    currentBuffer = state.buffer,
                    newChunk = event.text,
                    isThinking = state.isThinking,
                )
            state.buffer = processState.buffer
            state.isThinking = processState.isThinking
            processState.emittedSegments.forEach { segment ->
                emitLlamaPromptSegment(
                    scope = scope,
                    segment = segment,
                    targetModelType = targetModelType,
                )
            }
        }

        private suspend fun handleLlamaCompletedEvent(
            scope: ProducerScope<InferenceEvent>,
            state: LlamaPromptStreamState,
            targetModelType: ModelType,
        ) {
            if (state.buffer.isNotEmpty()) {
                if (state.isThinking) {
                    scope.send(InferenceEvent.Thinking(state.buffer, targetModelType))
                } else {
                    scope.send(InferenceEvent.PartialResponse(state.buffer, targetModelType))
                }
            }
            scope.send(InferenceEvent.Finished(targetModelType))
        }

        private fun cleanupLlamaTempImages(
            options: GenerationOptions,
            processedOptions: GenerationOptions,
        ) {
            // Clean up temp files created for this prompt
            if (options.imageUris.isEmpty()) return
            processedOptions.imageUris.forEach { uriString ->
                deleteLlamaTempImageIfNeeded(uriString)
            }
        }

        private fun deleteLlamaTempImageIfNeeded(uriString: String) {
            if (!uriString.startsWith("file://")) return
            try {
                val path = uriString.removePrefix("file://")
                val file = File(path)
                if (file.exists() && files.isTemporaryImage(file)) {
                    file.delete()
                    loggingPort.debug(TAG, "Cleaned up temp image: $path")
                }
            } catch (e: Exception) {
                loggingPort.warning(TAG, "Failed to clean up temp image $uriString", e)
            }
        }

        private fun failClosedOnEncryptedImage(
            uri: String,
            cause: Exception,
            createdTempFiles: List<File>,
        ): Nothing {
            createdTempFiles.forEach { runCatching { it.delete() } }
            throw IllegalStateException(
                "Encrypted image unavailable (vault locked or corrupt); refusing raw-path fallback: $uri",
                cause,
            )
        }

        private fun isEncryptedAtRest(uri: String): Boolean {
            val path = uri.removePrefix("file://")
            if (path == uri) return false
            val file = File(path)
            if (!file.exists()) return false
            val header = ByteArray(EncryptedMediaFileFormat.MAGIC.size)
            val read = runCatching { file.inputStream().use { it.read(header) } }.getOrDefault(-1)
            return read == header.size && EncryptedMediaFileFormat.isEncrypted(header)
        }

        private suspend fun streamBufferedGeneration(
            events: Flow<GenerationEvent>,
            targetModelType: ModelType,
            emitVisible: Boolean,
            emitEvent: suspend (InferenceEvent) -> Unit,
            timing: InferenceTurnTiming? = null,
        ): BufferedGeneration {
            val state = BufferedStreamState()
            events.catch { throw it }.collect { event ->
                when (event) {
                    is GenerationEvent.Token ->
                        handleBufferedTokenEvent(
                            event = event,
                            state = state,
                            targetModelType = targetModelType,
                            emitVisible = emitVisible,
                            timing = timing,
                            emitEvent = emitEvent,
                            processThinkingTokens = processThinkingTokens,
                        )
                    is GenerationEvent.Completed ->
                        handleBufferedCompletedEvent(
                            event = event,
                            state = state,
                            targetModelType = targetModelType,
                            emitVisible = emitVisible,
                            timing = timing,
                            emitEvent = emitEvent,
                            processThinkingTokens = processThinkingTokens,
                        )
                    is GenerationEvent.Error -> {
                        throw event.throwable
                    }
                }
            }
            return state.toBufferedGeneration()
        }

        private fun BufferedStreamState.toBufferedGeneration(): BufferedGeneration =
            BufferedGeneration(
                fullText = completedText.orEmpty(),
                accumulatedThought = accumulatedThought.toString(),
                promptTokens = promptTokens,
                generatedTokens = generatedTokens,
                prefixReusedTokens = prefixReusedTokens,
            )



    private fun toLlamaDomainMessage(message: AgentLoopMessage): DomainChatMessage {
        val kind = message.classify(attachImages = false, pendingToolCallIds = mutableSetOf())
        return when (kind) {
            is AgentLoopRowKind.EngineInternal ->
                DomainChatMessage(
                    role = Role.SYSTEM,
                    content = kind.wireText,
                )
            is AgentLoopRowKind.ToolResult ->
                DomainChatMessage(
                    role = Role.USER,
                    content = toolEnvelopeParserPort.buildToolResultMessage(message.content),
                )
            is AgentLoopRowKind.SystemPrompt ->
                DomainChatMessage(role = Role.SYSTEM, content = message.content)
            is AgentLoopRowKind.UserText ->
                DomainChatMessage(role = Role.USER, content = message.content)
            is AgentLoopRowKind.CompactSummary ->
                DomainChatMessage(role = Role.ASSISTANT, content = message.content)
            is AgentLoopRowKind.AssistantText ->
                DomainChatMessage(role = Role.ASSISTANT, content = message.content)
            null -> DomainChatMessage(role = message.role, content = message.content)
        }
    }

        private fun injectSidecarIntoLastUserMessage(
            messages: List<DomainChatMessage>,
            contextSidecars: String?,
        ): List<DomainChatMessage> {
            if (contextSidecars.isNullOrBlank()) return messages
            val lastUserIndex = messages.indexOfLast { it.role == Role.USER }
            if (lastUserIndex < 0) return messages

            return messages.mapIndexed { index, message ->
                if (index == lastUserIndex) {
                    message.copy(content = "[context]\n$contextSidecars\n[/context]\n\n${message.content}")
                } else {
                    message
                }
            }
        }

        private fun invalidateKvContinuation() {
            kvContinuationValid = false
        }

    }

private data class SessionSignature(
    val modelId: LocalModelId,
    val configId: LocalModelConfigurationId,
    val reasoningBudget: Int,
    val temperature: Float,
    val topK: Int,
    val topP: Float,
    val maxTokens: Int,
    val contextWindow: Int,
)

private data class BufferedGeneration(
    val fullText: String,
    val accumulatedThought: String = "",
    val promptTokens: Int? = null,
    val generatedTokens: Int? = null,
    val prefixReusedTokens: Int? = null,
)

private data class LlamaTurnHistoryPlan(
    val domainHistory: List<DomainChatMessage>,
    val prevMessageCount: Int,
)

private class BufferedStreamState {
    var completedText: String? = null
    var promptTokens: Int? = null
    var generatedTokens: Int? = null
    var prefixReusedTokens: Int? = null
    val accumulatedThought = StringBuilder()
    var isThinking = false
    var buffer = ""
    var sawToken = false
}

private fun requireMmprojCompanionIfNeeded(
    options: GenerationOptions,
    asset: LocalModelAsset,
    mmprojPath: String?,
) {
    val requiresMmproj =
        options.imageUris.isNotEmpty() &&
            asset.metadata.isMultimodal &&
            asset.metadata.modelFileFormat == ModelFileFormat.GGUF
    if (requiresMmproj && mmprojPath.isNullOrBlank()) {
        throw IllegalStateException("Vision-capable GGUF model requires an mmproj companion file.")
    }
}

private fun buildSamplingConfig(
    activeConfig: ActiveModelConfiguration,
    signature: SessionSignature,
): LlamaSamplingConfig =
    LlamaSamplingConfig(
        temperature = signature.temperature,
        topP = signature.topP,
        topK = signature.topK,
        minP = activeConfig.minP?.toFloat() ?: 0.0f,
        maxTokens = signature.maxTokens,
        contextWindow = signature.contextWindow,
        batchSize = 512,
        gpuLayers = 0,
        thinkingEnabled = signature.reasoningBudget > 0,
        repeatPenalty = activeConfig.repetitionPenalty?.toFloat() ?: 1.1f,
    )

private fun findPrefixMismatchIndex(
    sessionMessages: List<AgentLoopMessage>,
    storedTranscript: List<AgentLoopMessage>,
): Int =
    sessionMessages
        .zip(storedTranscript)
        .indexOfFirst { (new, old) -> new.role != old.role || new.content != old.content }

private fun isKvContinuationValid(
    revision: Long?,
    systemPrompt: String,
    sessionMessages: List<AgentLoopMessage>,
    prefixMismatchIndex: Int,
    continuationValid: Boolean,
    storedRevision: Long?,
    storedSystemPrompt: String?,
    storedTranscriptSize: Int,
): Boolean {
    val revisionMatches = revision == storedRevision
    val systemPromptMatches = systemPrompt == storedSystemPrompt
    val grewTranscript = sessionMessages.size > storedTranscriptSize
    return continuationValid &&
        revisionMatches &&
        systemPromptMatches &&
        grewTranscript &&
        prefixMismatchIndex < 0
}

private fun describePrefixMismatch(
    sessionMessages: List<AgentLoopMessage>,
    storedTranscript: List<AgentLoopMessage>,
    prefixMismatchIndex: Int,
    previewLength: Int,
): String {
    if (prefixMismatchIndex < 0) return ""
    val new = sessionMessages[prefixMismatchIndex]
    val old = storedTranscript[prefixMismatchIndex]
    return " mismatchAt=$prefixMismatchIndex newRole=${new.role} oldRole=${old.role}" +
        " newContent='${new.content.take(previewLength)}'" +
        " oldContent='${old.content.take(previewLength)}'"
}

private fun resolveTurnHistoryPlan(
    continuation: Boolean,
    newMessagesAsSent: List<DomainChatMessage>,
    priorTranscriptAsSent: List<DomainChatMessage>,
): LlamaTurnHistoryPlan {
    if (!continuation) {
        return LlamaTurnHistoryPlan(
            domainHistory = newMessagesAsSent,
            prevMessageCount = 0,
        )
    }
    return LlamaTurnHistoryPlan(
        domainHistory = priorTranscriptAsSent + newMessagesAsSent,
        prevMessageCount = priorTranscriptAsSent.size + 1,
    )
}

private suspend fun forwardBufferedLlamaEvent(
    event: InferenceEvent,
    onTextToken: suspend (String) -> Unit,
    onThinkingToken: suspend (String) -> Unit,
) {
    when (event) {
        is InferenceEvent.Thinking -> onThinkingToken(event.chunk)
        is InferenceEvent.PartialResponse -> onTextToken(event.chunk)
        else -> Unit
    }
}

private fun buildLlamaTurnTelemetry(
    buffered: BufferedGeneration,
    rawText: String,
    turnOptions: GenerationOptions,
    timing: InferenceTurnTiming?,
    captureContext: InferenceTelemetrySupport.CaptureContext?,
    telemetrySupport: InferenceTelemetrySupport?,
): TurnTelemetry? {
    val outputTokens =
        buffered.generatedTokens
            ?: estimateTokenCount(rawText)
    val reasoningTokens = estimateTokenCount(buffered.accumulatedThought)
    val inputTokens =
        listOfNotNull(buffered.prefixReusedTokens, buffered.promptTokens)
            .takeIf { it.isNotEmpty() }
            ?.sum()
    if (telemetrySupport == null || timing == null || captureContext == null) {
        return null
    }
    return telemetrySupport.localTurnTelemetry(
        context = captureContext,
        providerLabel = "llama.cpp",
        modelLabel = turnOptions.modelId ?: "local",
        timing = timing,
        outputTokens = outputTokens,
        inputTokens = inputTokens,
        cacheReadInputTokens = buffered.prefixReusedTokens,
        reasoningTokens = reasoningTokens,
    )
}

private fun truncateLlamaImageUris(
    options: GenerationOptions,
    loggingPort: LoggingPort,
    tag: String,
): List<String> {
    val imageUris = options.imageUris
    if (imageUris.size <= 1) return imageUris
    loggingPort.warning(tag, "Llama supports only 1 image per request. Ignoring extra images.")
    return listOf(imageUris.first())
}

private suspend fun emitLlamaPromptSegment(
    scope: ProducerScope<InferenceEvent>,
    segment: ProcessThinkingTokensUseCase.EmittedSegment,
    targetModelType: ModelType,
) {
    when (segment.kind) {
        SegmentKind.THINKING -> {
            scope.send(InferenceEvent.Thinking(segment.text, targetModelType))
        }
        SegmentKind.VISIBLE -> {
            scope.send(InferenceEvent.PartialResponse(segment.text, targetModelType))
        }
    }
}

private suspend fun emitBufferedSegment(
    segment: ProcessThinkingTokensUseCase.EmittedSegment,
    state: BufferedStreamState,
    targetModelType: ModelType,
    emitVisible: Boolean,
    timing: InferenceTurnTiming?,
    emitEvent: suspend (InferenceEvent) -> Unit,
) {
    when (segment.kind) {
        SegmentKind.THINKING -> {
            timing?.markFirstOutput()
            state.accumulatedThought.append(segment.text)
            emitEvent(InferenceEvent.Thinking(segment.text, targetModelType))
        }
        SegmentKind.VISIBLE -> {
            timing?.markFirstOutput()
            if (emitVisible) {
                emitEvent(InferenceEvent.PartialResponse(segment.text, targetModelType))
            }
        }
    }
}

private suspend fun forwardBufferedFallbackEvent(
    event: InferenceEvent,
    emitVisible: Boolean,
    emitEvent: suspend (InferenceEvent) -> Unit,
) {
    when (event) {
        is InferenceEvent.Thinking -> emitEvent(event)
        is InferenceEvent.PartialResponse -> if (emitVisible) emitEvent(event)
        else -> Unit
    }
}

private fun buildSessionSignature(
    asset: LocalModelAsset,
    configId: LocalModelConfigurationId,
    activeConfig: ActiveModelConfiguration,
    options: GenerationOptions,
    defaultTemperature: Float,
    defaultTopP: Float,
): SessionSignature {
    val targetTemperature = options.temperature ?: activeConfig.temperature?.toFloat() ?: defaultTemperature
    val targetTopK = options.topK ?: activeConfig.topK ?: 40
    val targetTopP = options.topP ?: activeConfig.topP?.toFloat() ?: defaultTopP
    val targetMaxTokens = options.maxTokens ?: activeConfig.maxTokens ?: 4096
    val targetContextWindow = activeConfig.contextWindow ?: 4096
    return SessionSignature(
        modelId = asset.metadata.id,
        configId = configId,
        reasoningBudget = options.reasoningBudget,
        temperature = targetTemperature,
        topK = targetTopK,
        topP = targetTopP,
        maxTokens = targetMaxTokens,
        contextWindow = targetContextWindow,
    )
}

private suspend fun stopLlamaGenerationQuietly(
    sessionManager: LlamaChatSessionManager,
    loggingPort: LoggingPort,
    tag: String,
) {
    // Stop the native llama.cpp engine if still generating
    try {
        sessionManager.stopCurrentGeneration()
    } catch (e: Exception) {
        // Best-effort stop; engine may already be idle or shut down
        loggingPort.warning(tag, "Failed to stop current generation", e)
    }
}

private suspend fun handleBufferedTokenEvent(
    event: GenerationEvent.Token,
    state: BufferedStreamState,
    targetModelType: ModelType,
    emitVisible: Boolean,
    timing: InferenceTurnTiming?,
    emitEvent: suspend (InferenceEvent) -> Unit,
    processThinkingTokens: ProcessThinkingTokensUseCase,
) {
    state.sawToken = true
    val processState =
        processThinkingTokens(
            currentBuffer = state.buffer,
            newChunk = event.text,
            isThinking = state.isThinking,
        )
    state.buffer = processState.buffer
    state.isThinking = processState.isThinking
    processState.emittedSegments.forEach { segment ->
        emitBufferedSegment(
            segment = segment,
            state = state,
            targetModelType = targetModelType,
            emitVisible = emitVisible,
            timing = timing,
            emitEvent = emitEvent,
        )
    }
}

private suspend fun handleBufferedCompletedEvent(
    event: GenerationEvent.Completed,
    state: BufferedStreamState,
    targetModelType: ModelType,
    emitVisible: Boolean,
    timing: InferenceTurnTiming?,
    emitEvent: suspend (InferenceEvent) -> Unit,
    processThinkingTokens: ProcessThinkingTokensUseCase,
) {
    state.promptTokens = event.promptTokens
    state.generatedTokens = event.generatedTokens
    state.prefixReusedTokens = event.prefixReusedTokens
    if (state.sawToken) {
        flushBufferedRemainder(
            state = state,
            targetModelType = targetModelType,
            emitVisible = emitVisible,
            timing = timing,
            emitEvent = emitEvent,
        )
    } else if (event.fullText.isNotBlank()) {
        emitProcessedText(
            rawText = event.fullText,
            targetModelType = targetModelType,
            timing = timing,
            emitEvent = { streamedEvent ->
                forwardBufferedFallbackEvent(
                    event = streamedEvent,
                    emitVisible = emitVisible,
                    emitEvent = emitEvent,
                )
            },
            processThinkingTokens = processThinkingTokens,
        )
    }
    state.completedText = event.fullText
}

private suspend fun flushBufferedRemainder(
    state: BufferedStreamState,
    targetModelType: ModelType,
    emitVisible: Boolean,
    timing: InferenceTurnTiming?,
    emitEvent: suspend (InferenceEvent) -> Unit,
) {
    if (state.buffer.isEmpty()) return
    if (state.isThinking) {
        timing?.markFirstOutput()
        state.accumulatedThought.append(state.buffer)
        emitEvent(InferenceEvent.Thinking(state.buffer, targetModelType))
    } else {
        timing?.markFirstOutput()
        if (emitVisible) {
            emitEvent(InferenceEvent.PartialResponse(state.buffer, targetModelType))
        }
    }
}

private suspend fun emitProcessedText(
    rawText: String,
    targetModelType: ModelType,
    emitEvent: suspend (InferenceEvent) -> Unit,
    timing: InferenceTurnTiming? = null,
    processThinkingTokens: ProcessThinkingTokensUseCase,
) {
    var isThinking = false
    var buffer = ""
    val state =
        processThinkingTokens(
            currentBuffer = buffer,
            newChunk = rawText,
            isThinking = isThinking,
        )
    buffer = state.buffer
    isThinking = state.isThinking

    state.emittedSegments.forEach { segment ->
        when (segment.kind) {
            SegmentKind.THINKING -> {
                timing?.markFirstOutput()
                emitEvent(InferenceEvent.Thinking(segment.text, targetModelType))
            }
            SegmentKind.VISIBLE -> {
                timing?.markFirstOutput()
                emitEvent(InferenceEvent.PartialResponse(segment.text, targetModelType))
            }
        }
    }

    if (buffer.isNotEmpty()) {
        if (isThinking) {
            timing?.markFirstOutput()
            emitEvent(InferenceEvent.Thinking(buffer, targetModelType))
        } else {
            timing?.markFirstOutput()
            emitEvent(InferenceEvent.PartialResponse(buffer, targetModelType))
        }
    }
}
