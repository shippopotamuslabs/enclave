package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.LOCAL_TELEMETRY_PROVIDER
import com.browntowndev.enclave.core.infrastructure.inference.wire.AgentLoopRowKind
import com.browntowndev.enclave.core.infrastructure.inference.wire.classify
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.ChatMessage as DomainChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.GenerationEvent
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.LlamaModelConfig
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.media.EncryptedMediaFileFormat
import java.io.File
import java.util.concurrent.CancellationException as JavaCancellationException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Implementation of LlmInferencePort using llama.cpp via JNI.
 * Bridges the llama.cpp GenerationEvent to the domain's InferenceEvent.
 * Resolves the active model from [LocalModelPort] at runtime, eliminating
 * the need for explicit configure() calls at provision time.
 */
// ENC-943 (TooManyFunctions, 24 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
// ENC-943 (LargeClass, 545 lines): Large cohesive implementation/facade over delegated logic; grouping rejected: splitting would scatter one lifecycle across classes.
@Suppress("TooManyFunctions", "LargeClass")
class LlamaInferenceServiceImpl
    // ENC-1434 (LongParameterList): Hilt @Inject constructor; each parameter is a distinct port in the provision graph.
    @Suppress("LongParameterList")
    @Inject
    internal constructor(
        private val sessionManager: LlamaChatSessionManager,
        private val processThinkingTokens: ProcessThinkingTokensUseCase,
        private val localModelRepository: LocalModelPort,
        private val activeModelProvider: ActiveModelProviderPort,
        private val files: LlamaInferenceFiles,
        private val modelType: ModelType,
        private val toolEnvelopeParserPort: ToolEnvelopeParserPort,
        @Suppress("UnusedPrivateProperty") // Injected for mutation tests; streaming holdback lives in core/agent.
        private val toolStreamGatePort: ToolStreamGatePort,
        private val telemetrySupport: InferenceTelemetrySupport? = null,
        private val modelIntegrityVerifier: ModelFileIntegrityVerifierPort,
        private val turnSteerFeed: CloudTurnSteerFeed? = null,
        private val telemetry: Telemetry? = null,
    ) : RustCompatibleInferenceService, LlamaSteerHost {
        companion object {
            private const val TAG = "LlamaInferenceService"
            private const val DEFAULT_TEMPERATURE = 0.7f
            private const val DEFAULT_TOP_P = 0.9f
        }

        private val mutex = Mutex()
        private var currentSignature: SessionSignature? = null
        @Volatile
        private var lastResolvedModelId: String? = null
        private var history: List<DomainChatMessage> = emptyList()
        private val kvHolder = LlamaKvContinuationHolder()
        private var isInitialized = false

        override val resolvedModelId: String?
            get() = lastResolvedModelId ?: currentSignature?.modelId?.value

        override val telemetryProvider: String?
            get() = LOCAL_TELEMETRY_PROVIDER

        /**
         * Ensures the engine is loaded with the current model from registry.
         * If the model or config has changed since last load, tears down and reloads.
         */
        override suspend fun ensureModelLoaded(
            modelType: ModelType,
            options: GenerationOptions,
            onLoading: suspend () -> Unit,
        ) {
            val resolved = resolveActiveLocalAsset(modelType)
            val newSignature =
                buildSessionSignature(
                    asset = resolved.asset,
                    configId = resolved.configId,
                    activeConfig = resolved.activeConfig,
                    options = options,
                    defaults =
                        SessionSamplerDefaults(
                            defaultTemperature = DEFAULT_TEMPERATURE,
                            defaultTopP = DEFAULT_TOP_P,
                        ),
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
            lastResolvedModelId = asset.metadata.id.value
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
                filePath = DownloadedModelPath(modelPath),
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
                    filePath = DownloadedModelPath(mmprojPath),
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
                    DebugLog.w(TAG, "Error shutting down session", e)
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
                    DebugLog.w(TAG, "Error clearing conversation", e)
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

        override suspend fun recordHistory(messages: List<DomainChatMessage>) {
            mutex.withLock { history = messages }
        }

        private fun singleTurnPlannerCallbacks(): SingleTurnPlannerCallbacks =
            SingleTurnPlannerCallbacks(
                toDomainMessage = ::toDomainMessage,
                injectSidecar = ::injectSidecarIntoLastUserMessage,
                logDecision = { revision, prompt, messages, mismatchIndex ->
                    kvHolder.snapshot().logKvContinuationDecision(
                        revision = revision,
                        systemPrompt = prompt,
                        sessionMessages = messages,
                        prefixMismatchIndex = mismatchIndex,
                    )
                },
            )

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
            val plan =
                planCompleteSingleTurn(
                    inputs =
                        SingleTurnPlanningInputs(
                            sessionMessages = sessionMessages,
                            systemPrompt = systemPrompt,
                            contextSidecars = contextSidecars,
                            availableTools = availableTools,
                        ),
                    planningOptions =
                        SingleTurnPlanningOptions(
                            allowToolCall = allowToolCall,
                            options = options,
                            modelType = modelType,
                            kvState = kvHolder.snapshot(),
                        ),
                    tag = TAG,
                    callbacks = singleTurnPlannerCallbacks(),
                )

            mutex.withLock {
                history = plan.domainHistory
            }
            try {
                return LlamaSteerResumeRunner(
                    host = this,
                    sessionManager = sessionManager,
                    processThinkingTokens = processThinkingTokens,
                    telemetrySupport = telemetrySupport,
                    turnSteerFeed = turnSteerFeed,
                    telemetry = telemetry,
                    modelType = modelType,
                    mutex = mutex,
                    kvHolder = kvHolder,
                ).executeCompleteSingleTurn(
                    plan = plan,
                    systemPrompt = systemPrompt,
                    onTextToken = onTextToken,
                    onThinkingToken = onThinkingToken,
                    onLifecycleEvent = onLifecycleEvent,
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
                val producerScope: ProducerScope<InferenceEvent> = this
                val prepared =
                    prepareLlamaPrompt(
                        scope = producerScope,
                        options = options,
                        tag = TAG,
                        callbacks =
                            LlamaPromptPreparationCallbacks(
                                downscaleImages = ::downscaleLlamaImages,
                                prepareEngine = ::prepareLlamaEngine,
                                cleanupTempImages = ::cleanupLlamaTempImages,
                            ),
                    ) ?: return@channelFlow
                runLlamaPromptStream(
                    scope = producerScope,
                    request =
                        LlamaPromptStreamRequest(
                            prompt = prompt,
                            options = options,
                            processedOptions = prepared.processedOptions,
                            targetModelType = prepared.targetModelType,
                            closeConversation = closeConversation,
                        ),
                )
            }.flowOn(Dispatchers.Default)

        private suspend fun runLlamaPromptStream(
            scope: ProducerScope<InferenceEvent>,
            request: LlamaPromptStreamRequest,
        ) {
            val prompt = request.prompt
            val options = request.options
            val processedOptions = request.processedOptions
            val targetModelType = request.targetModelType
            val closeConversation = request.closeConversation
            val streamState = LlamaPromptStreamState()

            try {
                sessionManager.sendUserMessage(prompt)

                // Use options-aware streaming instead of mutating samplingConfig
                sessionManager.streamAssistantResponseWithOptions(processedOptions).collect { event ->
                    when (event) {
                        is GenerationEvent.Token ->
                            handleLlamaTokenEvent(
                                scope = scope,
                                event = event,
                                state = streamState,
                                targetModelType = targetModelType,
                            )
                        is GenerationEvent.Completed ->
                            handleLlamaCompletedEvent(
                                scope = scope,
                                state = streamState,
                                targetModelType = targetModelType,
                            )
                        is GenerationEvent.Error -> {
                            scope.send(InferenceEvent.Error(event.throwable, targetModelType))
                        }
                    }
                }

                if (closeConversation) {
                    sessionManager.clearConversation()
                }
            } catch (e: CancellationException) {
                DebugLog.d(TAG, "sendPrompt cancelled targetModelType=$targetModelType")
                scope.send(InferenceEvent.Finished(targetModelType))
                throw e
            } catch (e: Exception) {
                scope.send(InferenceEvent.Error(e, targetModelType))
            } finally {
                stopLlamaGenerationQuietly(
                    sessionManager = sessionManager,
                    tag = TAG,
                )
                cleanupLlamaTempImages(
                    options = options,
                    processedOptions = processedOptions,
                )
            }
        }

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
                DebugLog.w(TAG, "Failed to downscale image $uri", e)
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
                    DebugLog.d(TAG, "Cleaned up temp image: $path")
                }
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to clean up temp image $uriString", e)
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

        override fun toDomainMessage(message: AgentLoopMessage): DomainChatMessage {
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

        private fun invalidateKvContinuation() {
            kvHolder.invalidate()
        }

    }

internal class KvContinuationState(
    val rawTranscript: List<AgentLoopMessage>,
    val transcriptAsSent: List<DomainChatMessage>,
    val systemPrompt: String?,
    val revision: Long?,
    val continuationValid: Boolean,
)

internal data class SingleTurnPlan(
    val targetModelType: ModelType,
    val revision: Long?,
    val continuation: Boolean,
    val domainHistory: List<DomainChatMessage>,
    val prevMessageCount: Int,
    val turnOptions: GenerationOptions,
    val sessionMessages: List<AgentLoopMessage>,
    val contextSidecars: String?,
    val availableTools: List<ToolDefinition>,
    val allowToolCall: Boolean,
    val sourceOptions: GenerationOptions,
)

private const val MISMATCH_LOG_PREVIEW_LENGTH = 80

/**
 * Sidecars belong to the turn's originating user prompt. In a steer
 * follow-up history the last user message is the steer envelope
 * (ENC-1236), which must never receive them while a real user prompt
 * exists earlier in the list.
 */
internal fun injectSidecarIntoLastUserMessage(
    messages: List<DomainChatMessage>,
    contextSidecars: String?,
): List<DomainChatMessage> {
    if (contextSidecars.isNullOrBlank()) return messages
    val userIndices = messages.indices.filter { messages[it].role == Role.USER }
    val lastUserIndex =
        userIndices.lastOrNull { !messages[it].content.startsWith(SteeringEnvelope.MARKER) }
            ?: userIndices.lastOrNull()
            ?: return messages

    return messages.mapIndexed { index, message ->
        if (index == lastUserIndex) {
            message.copy(content = "[context]\n$contextSidecars\n[/context]\n\n${message.content}")
        } else {
            message
        }
    }
}

private const val LLAMA_KV_LOG_TAG = "LlamaInferenceService"

internal fun KvContinuationState.logKvContinuationDecision(
    revision: Long?,
    systemPrompt: String,
    sessionMessages: List<AgentLoopMessage>,
    prefixMismatchIndex: Int,
) {
    val mismatchDetail =
        describePrefixMismatch(
            sessionMessages = sessionMessages,
            storedTranscript = rawTranscript,
            prefixMismatchIndex = prefixMismatchIndex,
            previewLength = MISMATCH_LOG_PREVIEW_LENGTH,
        )
    DebugLog.d(
        LLAMA_KV_LOG_TAG,
        "kv_continuation=false valid=$continuationValid" +
            " revisionMatch=${revision == this.revision}" +
            " (rev=$revision stored=${this.revision})" +
            " systemPromptMatch=${systemPrompt == this.systemPrompt}" +
            " sizeOk=${sessionMessages.size > rawTranscript.size}" +
            " (new=${sessionMessages.size} stored=${rawTranscript.size})" +
            mismatchDetail,
    )
}

/** Messages and tools to plan one complete Llama single turn from (ENC-1434 grouping). */
internal data class SingleTurnPlanningInputs(
    val sessionMessages: List<AgentLoopMessage>,
    val systemPrompt: String,
    val contextSidecars: String?,
    val availableTools: List<ToolDefinition>,
)

/** Options and KV state for planning one complete Llama single turn (ENC-1434 grouping). */
internal data class SingleTurnPlanningOptions(
    val allowToolCall: Boolean,
    val options: GenerationOptions,
    val modelType: ModelType,
    val kvState: KvContinuationState,
)

/** Planner callbacks supplied by the owning service (ENC-1434 grouping). */
internal data class SingleTurnPlannerCallbacks(
    val toDomainMessage: (AgentLoopMessage) -> DomainChatMessage,
    val injectSidecar: (List<DomainChatMessage>, String?) -> List<DomainChatMessage>,
    val logDecision: (Long?, String, List<AgentLoopMessage>, Int) -> Unit,
)

internal fun planCompleteSingleTurn(
    inputs: SingleTurnPlanningInputs,
    planningOptions: SingleTurnPlanningOptions,
    tag: String,
    callbacks: SingleTurnPlannerCallbacks,
): SingleTurnPlan {
    val sessionMessages = inputs.sessionMessages
    val options = planningOptions.options
    val kvState = planningOptions.kvState
    val (toDomainMessage, injectSidecar, logDecision) = callbacks
    val targetModelType = options.modelType ?: planningOptions.modelType
    if (options.imageUris.isNotEmpty()) {
        DebugLog.w(tag, "Images are not supported in Llama agent loop turns; imageUris will be ignored")
    }
    val revision = options.transcriptRevision
    // Ids and metadata are session-local; only role+content affect the rendered prompt.
    val prefixMismatchIndex =
        findPrefixMismatchIndex(sessionMessages = sessionMessages, storedTranscript = kvState.rawTranscript)
    val continuation =
        resolveKvContinuation(
            inputs =
                KvContinuationInputs(
                    revision = revision,
                    systemPrompt = inputs.systemPrompt,
                    sessionMessages = sessionMessages,
                ),
            prefixMismatchIndex = prefixMismatchIndex,
            kvState = kvState,
            logDecision = logDecision,
        )
    val newMessages =
        if (continuation) {
            sessionMessages.drop(kvState.rawTranscript.size).map(toDomainMessage)
        } else {
            sessionMessages.map(toDomainMessage)
        }
    val newMessagesAsSent = injectSidecar(newMessages, inputs.contextSidecars)
    val historyPlan =
        resolveTurnHistoryPlan(
            continuation = continuation,
            newMessagesAsSent = newMessagesAsSent,
            priorTranscriptAsSent = kvState.transcriptAsSent,
        )
    val turnOptions =
        options.copy(
            toolingEnabled = planningOptions.allowToolCall && inputs.availableTools.isNotEmpty(),
            activeTools = inputs.availableTools,
            systemPrompt = inputs.systemPrompt.ifBlank { options.systemPrompt },
        )
    return SingleTurnPlan(
        targetModelType = targetModelType,
        revision = revision,
        continuation = continuation,
        domainHistory = historyPlan.domainHistory,
        prevMessageCount = historyPlan.prevMessageCount,
        turnOptions = turnOptions,
        sessionMessages = sessionMessages,
        contextSidecars = inputs.contextSidecars,
        availableTools = inputs.availableTools,
        allowToolCall = planningOptions.allowToolCall,
        sourceOptions = options,
    )
}

private fun resolveKvContinuation(
    inputs: KvContinuationInputs,
    prefixMismatchIndex: Int,
    kvState: KvContinuationState,
    logDecision: (Long?, String, List<AgentLoopMessage>, Int) -> Unit,
): Boolean {
    val continuation =
        isKvContinuationValid(
            inputs = inputs,
            stored =
                StoredKvContinuation(
                    revision = kvState.revision,
                    systemPrompt = kvState.systemPrompt,
                    transcriptSize = kvState.rawTranscript.size,
                ),
            prefixMismatchIndex = prefixMismatchIndex,
            continuationValid = kvState.continuationValid,
        )
    if (!continuation) {
        logDecision(inputs.revision, inputs.systemPrompt, inputs.sessionMessages, prefixMismatchIndex)
    }
    return continuation
}

internal data class LlamaPromptStreamRequest(
    val prompt: String,
    val options: GenerationOptions,
    val processedOptions: GenerationOptions,
    val targetModelType: ModelType,
    val closeConversation: Boolean,
)

private class PreparedLlamaPrompt(
    val targetModelType: ModelType,
    val processedOptions: GenerationOptions,
)

/** Service callbacks prepareLlamaPrompt needs from its owner (ENC-1434 grouping). */
private data class LlamaPromptPreparationCallbacks(
    val downscaleImages: suspend (GenerationOptions, List<String>) -> GenerationOptions,
    val prepareEngine: suspend (ProducerScope<InferenceEvent>, ModelType, GenerationOptions) -> Boolean,
    val cleanupTempImages: (GenerationOptions, GenerationOptions) -> Unit,
)

private suspend fun prepareLlamaPrompt(
    scope: ProducerScope<InferenceEvent>,
    options: GenerationOptions,
    tag: String,
    callbacks: LlamaPromptPreparationCallbacks,
): PreparedLlamaPrompt? {
    val (downscaleImages, prepareEngine, cleanupTempImages) = callbacks
    // Get model type from options (we'll need to add it to GenerationOptions)
    val targetModelType = options.modelType ?: ModelType.DEFAULT
    val imageUrisToProcess =
        truncateLlamaImageUris(
            options = options,
            tag = tag,
        )

    // Downscale images and save them to temporary files for the JNI engine
    val processedOptions =
        downscaleImages(
            options,
            imageUrisToProcess,
        )
    if (
        !prepareEngine(
            scope,
            targetModelType,
            processedOptions,
        )
    ) {
        cleanupTempImages(
            options,
            processedOptions,
        )
        return null
    }
    return PreparedLlamaPrompt(
        targetModelType = targetModelType,
        processedOptions = processedOptions,
    )
}
