package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.GenerationEvent
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.LlamaModelConfig
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.media.EncryptedMediaFileFormat
import com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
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
// ENC-943 (TooManyFunctions, 34 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
// ENC-943 (LargeClass, 596 lines): Large cohesive implementation/facade over delegated logic; grouping rejected: splitting would scatter one lifecycle across classes.
@Suppress("TooManyFunctions", "LargeClass")
class LlamaInferenceServiceImpl
    // ENC-943 (LongParameterList, 13 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    internal constructor(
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
        private val turnSteerFeed: CloudTurnSteerFeed? = null,
        private val emitOperationOutcome: EmitOperationOutcomeUseCase? = null,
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
        private var steerAfterToken: suspend () -> Unit = {}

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
            val plan =
                planCompleteSingleTurn(
                    sessionMessages = sessionMessages,
                    systemPrompt = systemPrompt,
                    contextSidecars = contextSidecars,
                    availableTools = availableTools,
                    allowToolCall = allowToolCall,
                    options = options,
                    modelType = modelType,
                    loggingPort = loggingPort,
                    tag = TAG,
                    kvState =
                        KvContinuationState(
                            rawTranscript = kvRawTranscript,
                            transcriptAsSent = kvTranscriptAsSent,
                            systemPrompt = kvSystemPrompt,
                            revision = kvTranscriptRevision,
                            continuationValid = kvContinuationValid,
                        ),
                    toDomainMessage = ::toLlamaDomainMessage,
                    injectSidecar = ::injectSidecarIntoLastUserMessage,
                    logDecision = ::logKvContinuationDecision,
                )

            mutex.withLock {
                history = plan.domainHistory
            }
            try {
                return executeCompleteSingleTurn(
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

        private suspend fun executeCompleteSingleTurn(
            plan: SingleTurnPlan,
            systemPrompt: String,
            onTextToken: suspend (String) -> Unit,
            onThinkingToken: suspend (String) -> Unit,
            onLifecycleEvent: suspend (InferenceEvent) -> Unit,
        ): AgentModelTurnResult {
            var current = plan
            var steered = false
            var carriedText = ""
            var foldedPartialText: String? = null
            val midTurnMessages = mutableListOf<AgentLoopMessage>()
            lateinit var slice: LlamaSliceOutput
            while (true) {
                val (sliceOut, stopRequested) =
                    streamSliceWithSteerStop(
                        plan = current,
                        steered = steered,
                        onTextToken = onTextToken,
                        onThinkingToken = onThinkingToken,
                        onLifecycleEvent = onLifecycleEvent,
                    )
                slice = sliceOut
                val (resumed, pending) =
                    resumeStoppedSliceOrCommit(
                        plan = current,
                        slice = slice,
                        stopRequested = stopRequested,
                        systemPrompt = systemPrompt,
                        onLifecycleEvent = onLifecycleEvent,
                    )
                if (resumed == null) break
                val steer = checkNotNull(pending) { "a resumed slice always folded a pending steer" }
                carriedText += slice.buffered.fullText
                val folded =
                    recordFoldedSteer(
                        slice = slice,
                        steer = steer,
                        targetModelType = current.targetModelType,
                        onLifecycleEvent = onLifecycleEvent,
                        midTurnMessages = midTurnMessages,
                    )
                if (foldedPartialText == null) foldedPartialText = folded
                current = resumed
                steered = true
            }
            return AgentModelTurnResult(
                assistantText = (carriedText + slice.buffered.fullText).takeIf { it.isNotBlank() },
                toolCalls = emptyList(),
                finishReason = AgentFinishReason.Stop,
                telemetry = slice.telemetry,
                midTurnMessages = midTurnMessages.toList(),
                foldedPartialText = foldedPartialText,
            )
        }

        /**
         * After one slice: commits KV continuation when no steer is pending,
         * else folds the pending steer and returns the follow-up plan with
         * the steer that was folded.
         */
        private suspend fun resumeStoppedSliceOrCommit(
            plan: SingleTurnPlan,
            slice: LlamaSliceOutput,
            stopRequested: Boolean,
            systemPrompt: String,
            onLifecycleEvent: suspend (InferenceEvent) -> Unit,
        ): Pair<SingleTurnPlan?, CloudSteerSubmit?> {
            val pending = if (stopRequested) peekPendingSteer(plan.sourceOptions) else null
            if (pending == null) {
                commitKvContinuation(
                    messages = plan.sessionMessages,
                    domainHistory = plan.domainHistory,
                    systemPrompt = systemPrompt,
                    revision = plan.revision,
                )
                return null to null
            }
            val resumed =
                resumeAfterStoppedSlice(
                    plan = plan,
                    buffered = slice.buffered,
                    pending = pending,
                    systemPrompt = systemPrompt,
                    onLifecycleEvent = onLifecycleEvent,
                )
            return resumed to pending
        }

        /** Streams one slice, stopping early when a steer lands mid-slice (first steer only). */
        private suspend fun streamSliceWithSteerStop(
            plan: SingleTurnPlan,
            steered: Boolean,
            onTextToken: suspend (String) -> Unit,
            onThinkingToken: suspend (String) -> Unit,
            onLifecycleEvent: suspend (InferenceEvent) -> Unit,
        ): Pair<LlamaSliceOutput, Boolean> {
            var stopRequested = false
            val slice =
                streamOneSlice(
                    plan = plan,
                    onTextToken = onTextToken,
                    onThinkingToken = onThinkingToken,
                    onLifecycleEvent = onLifecycleEvent,
                    onAfterToken = {
                        stopRequested =
                            steerStopRequested(
                                steered = steered,
                                stopRequested = stopRequested,
                                options = plan.sourceOptions,
                            )
                    },
                )
            return slice to stopRequested
        }

        /**
         * ENC-1236 bookkeeping for one slice stopped by a folded steer: the
         * stopped slice's telemetry rides its own lifecycle event (the final
         * slice's telemetry rides the result, which the host emits), and the
         * folded exchange — partial slice, then envelope — is reported in
         * [midTurnMessages] so the committed provider transcript (and the
         * next turn's engine session rebuilt from it) carries the envelope
         * exactly once. assistantText stays the concatenation the engine
         * session receives via submitModelResponse. Returns the folded
         * partial text (F3 producer-stated prefix) or null when blank.
         */
        private suspend fun recordFoldedSteer(
            slice: LlamaSliceOutput,
            steer: CloudSteerSubmit,
            targetModelType: ModelType,
            onLifecycleEvent: suspend (InferenceEvent) -> Unit,
            midTurnMessages: MutableList<AgentLoopMessage>,
        ): String? {
            slice.telemetry?.let { telemetry ->
                onLifecycleEvent(InferenceEvent.TelemetryCaptured(telemetry, targetModelType))
            }
            if (slice.buffered.fullText.isNotBlank()) {
                midTurnMessages +=
                    AgentLoopMessage(
                        id = "partial-${steer.id}",
                        role = Role.ASSISTANT,
                        content = slice.buffered.fullText,
                    )
            }
            midTurnMessages +=
                AgentLoopMessage(
                    id = steer.id,
                    role = Role.USER,
                    content = SteeringEnvelope.modelFacing(steer.verbatim),
                )
            return slice.buffered.fullText.takeIf { it.isNotBlank() }
        }

        private suspend fun streamOneSlice(
            plan: SingleTurnPlan,
            onTextToken: suspend (String) -> Unit,
            onThinkingToken: suspend (String) -> Unit,
            onLifecycleEvent: suspend (InferenceEvent) -> Unit,
            onAfterToken: suspend () -> Unit,
        ): LlamaSliceOutput {
            val targetModelType = plan.targetModelType
            mutex.withLock { history = plan.domainHistory }
            ensureModelLoaded(targetModelType, plan.turnOptions) {
                onLifecycleEvent(InferenceEvent.EngineLoading(targetModelType))
            }
            val nativeContinuation = plan.continuation && kvContinuationValid
            val nativePrevMessageCount = if (nativeContinuation) plan.prevMessageCount else 0
            onLifecycleEvent(InferenceEvent.Processing(targetModelType))
            sessionManager.setHistory(plan.domainHistory)
            val timing = telemetrySupport?.let { InferenceTurnTiming() }
            val captureContext = telemetrySupport?.captureContext(plan.turnOptions)
            steerAfterToken = onAfterToken
            val buffered =
                try {
                    streamBufferedGeneration(
                        events =
                            sessionManager.streamAssistantResponseWithOptions(
                                options = plan.turnOptions,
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
                } finally {
                    steerAfterToken = {}
                }
            val telemetry =
                buildLlamaTurnTelemetry(
                    buffered = buffered,
                    rawText = buffered.fullText,
                    turnOptions = plan.turnOptions,
                    telemetryContext =
                        LlamaTelemetryContext(
                            timing = timing,
                            captureContext = captureContext,
                            telemetrySupport = telemetrySupport,
                        ),
                )
            return LlamaSliceOutput(buffered = buffered, telemetry = telemetry)
        }

        private suspend fun steerStopRequested(
            steered: Boolean,
            stopRequested: Boolean,
            options: GenerationOptions,
        ): Boolean {
            if (steered || stopRequested || peekPendingSteer(options) == null) return stopRequested
            sessionManager.stopCurrentGeneration()
            return true
        }

        private suspend fun peekPendingSteer(options: GenerationOptions): CloudSteerSubmit? {
            val feed = turnSteerFeed ?: return null
            val chatId = options.chatId ?: return null
            val assistantMessageId = options.assistantMessageId ?: return null
            return feed.peek(ActiveChatTurnKey(chatId = chatId, assistantMessageId = assistantMessageId))
        }

        private suspend fun commitKvContinuation(
            messages: List<AgentLoopMessage>,
            domainHistory: List<DomainChatMessage>,
            systemPrompt: String,
            revision: Long?,
        ) {
            mutex.withLock {
                kvRawTranscript = messages.toList()
                kvTranscriptAsSent = domainHistory.toList()
                kvSystemPrompt = systemPrompt
                kvTranscriptRevision = revision
                kvContinuationValid = true
            }
        }

        private suspend fun resumeAfterStoppedSlice(
            plan: SingleTurnPlan,
            buffered: BufferedGeneration,
            pending: CloudSteerSubmit,
            systemPrompt: String,
            onLifecycleEvent: suspend (InferenceEvent) -> Unit,
        ): SingleTurnPlan? {
            val missedPrefix = plan.continuation && buffered.prefixReusedTokens == 0
            if (missedPrefix) {
                invalidateKvContinuation()
            } else {
                commitKvContinuation(
                    messages = plan.sessionMessages,
                    domainHistory = plan.domainHistory,
                    systemPrompt = systemPrompt,
                    revision = plan.revision,
                )
            }
            if (!consumePendingSteer(plan.sourceOptions, pending.id)) return null
            val followUpMessages =
                plan.sessionMessages +
                    AgentLoopMessage(
                        id = "partial-${pending.id}",
                        role = Role.ASSISTANT,
                        content = buffered.fullText,
                    ) +
                    AgentLoopMessage(
                        id = pending.id,
                        role = Role.USER,
                        content = SteeringEnvelope.modelFacing(pending.verbatim),
                    )
            onLifecycleEvent(InferenceEvent.AnswerStreamBoundary(plan.targetModelType))
            val followUp =
                planFollowUp(
                    prior = plan,
                    sessionMessages = followUpMessages,
                    systemPrompt = systemPrompt,
                )
            if (!followUp.continuation) {
                emitLlamaSteerPrefillFallback(
                    emitOperationOutcome,
                    llamaSteerPrefillWhy(
                        facts =
                            LlamaSteerPrefillFacts(
                                stoppedWithoutPrefix = missedPrefix,
                                continuationValid = kvContinuationValid,
                                revision = plan.revision,
                                storedRevision = kvTranscriptRevision,
                                systemPrompt = systemPrompt,
                                storedSystemPrompt = kvSystemPrompt,
                            ),
                        sessionMessages = followUpMessages,
                        storedTranscript = kvRawTranscript,
                    ),
                )
            }
            mutex.withLock { history = followUp.domainHistory }
            return followUp
        }

        private suspend fun consumePendingSteer(
            options: GenerationOptions,
            steerId: String,
        ): Boolean {
            val feed = turnSteerFeed ?: return false
            val chatId = options.chatId ?: return false
            val assistantMessageId = options.assistantMessageId ?: return false
            return feed.consumeFolded(
                key = ActiveChatTurnKey(chatId = chatId, assistantMessageId = assistantMessageId),
                steerId = steerId,
            )
        }

        private fun planFollowUp(
            prior: SingleTurnPlan,
            sessionMessages: List<AgentLoopMessage>,
            systemPrompt: String,
        ): SingleTurnPlan {
            val planned =
                planCompleteSingleTurn(
                    sessionMessages = sessionMessages,
                    systemPrompt = systemPrompt,
                    contextSidecars = null,
                    availableTools = prior.availableTools,
                    allowToolCall = prior.allowToolCall,
                    options = prior.sourceOptions,
                    modelType = modelType,
                    loggingPort = loggingPort,
                    tag = TAG,
                    kvState =
                        KvContinuationState(
                            rawTranscript = kvRawTranscript,
                            transcriptAsSent = kvTranscriptAsSent,
                            systemPrompt = kvSystemPrompt,
                            revision = kvTranscriptRevision,
                            continuationValid = kvContinuationValid,
                        ),
                    toDomainMessage = ::toLlamaDomainMessage,
                    injectSidecar = ::injectSidecarIntoLastUserMessage,
                    logDecision = ::logKvContinuationDecision,
                )
            // ENC-1236: a full-prefill follow-up re-renders the whole history,
            // so the context sidecars the first slice carried must come back —
            // on the ORIGINAL user message (injectSidecarIntoLastUserMessage
            // never targets the steer envelope), not dropped with the prefix.
            // The warm continuation path keeps the sidecar in its KV prefix
            // and its delta stays sidecar-free, exactly as planned above.
            if (planned.continuation || prior.contextSidecars.isNullOrBlank()) {
                return planned
            }
            return planned.copy(
                contextSidecars = prior.contextSidecars,
                domainHistory =
                    injectSidecarIntoLastUserMessage(
                        planned.domainHistory,
                        prior.contextSidecars,
                    ),
            )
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
                val producerScope: ProducerScope<InferenceEvent> = this
                val prepared =
                    prepareLlamaPrompt(
                        scope = producerScope,
                        options = options,
                        loggingPort = loggingPort,
                        tag = TAG,
                        downscaleImages = ::downscaleLlamaImages,
                        prepareEngine = ::prepareLlamaEngine,
                        cleanupTempImages = ::cleanupLlamaTempImages,
                    ) ?: return@channelFlow
                runLlamaPromptStream(
                    scope = producerScope,
                    prompt = prompt,
                    options = options,
                    processedOptions = prepared.processedOptions,
                    targetModelType = prepared.targetModelType,
                    closeConversation = closeConversation,
                )
            }.flowOn(Dispatchers.Default)

        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        private suspend fun runLlamaPromptStream(
            scope: ProducerScope<InferenceEvent>,
            prompt: String,
            options: GenerationOptions,
            processedOptions: GenerationOptions,
            targetModelType: ModelType,
            closeConversation: Boolean,
        ) {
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
                loggingPort.debug(TAG, "sendPrompt cancelled targetModelType=$targetModelType")
                scope.send(InferenceEvent.Finished(targetModelType))
                throw e
            } catch (e: Exception) {
                scope.send(InferenceEvent.Error(e, targetModelType))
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
            val collector =
                BufferedGenerationCollector(
                    emitVisible = emitVisible,
                    timing = timing,
                    targetModelType = targetModelType,
                    processThinkingTokens = processThinkingTokens,
                    emitEvent = emitEvent,
                )
            events.catch { throw it }.collect { event ->
                when (event) {
                    is GenerationEvent.Token -> {
                        collector.handleToken(event)
                        steerAfterToken()
                    }
                    is GenerationEvent.Completed -> collector.handleCompleted(event)
                    is GenerationEvent.Error -> {
                        throw event.throwable
                    }
                }
            }
            return collector.toBufferedGeneration()
        }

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

        /**
         * Sidecars belong to the turn's originating user prompt. In a steer
         * follow-up history the last user message is the steer envelope
         * (ENC-1236), which must never receive them while a real user prompt
         * exists earlier in the list.
         */
        private fun injectSidecarIntoLastUserMessage(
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

        private fun invalidateKvContinuation() {
            kvContinuationValid = false
        }

    }

private class KvContinuationState(
    val rawTranscript: List<AgentLoopMessage>,
    val transcriptAsSent: List<DomainChatMessage>,
    val systemPrompt: String?,
    val revision: Long?,
    val continuationValid: Boolean,
)

private class LlamaSliceOutput(
    val buffered: BufferedGeneration,
    val telemetry: TurnTelemetry?,
)

// ENC-943 (LongParameterList, 11 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
private data class SingleTurnPlan(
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

// ENC-943 (LongParameterList, 13 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
private fun planCompleteSingleTurn(
    sessionMessages: List<AgentLoopMessage>,
    systemPrompt: String,
    contextSidecars: String?,
    availableTools: List<ToolDefinition>,
    allowToolCall: Boolean,
    options: GenerationOptions,
    modelType: ModelType,
    loggingPort: LoggingPort,
    tag: String,
    kvState: KvContinuationState,
    toDomainMessage: (AgentLoopMessage) -> DomainChatMessage,
    injectSidecar: (List<DomainChatMessage>, String?) -> List<DomainChatMessage>,
    logDecision: (Long?, String, List<AgentLoopMessage>, Int) -> Unit,
): SingleTurnPlan {
    val targetModelType = options.modelType ?: modelType
    if (options.imageUris.isNotEmpty()) {
        loggingPort.warning(tag, "Images are not supported in Llama agent loop turns; imageUris will be ignored")
    }
    val revision = options.transcriptRevision
    // Ids and metadata are session-local; only role+content affect the rendered prompt.
    val prefixMismatchIndex =
        findPrefixMismatchIndex(
            sessionMessages = sessionMessages,
            storedTranscript = kvState.rawTranscript,
        )
    val continuation =
        resolveKvContinuation(
            inputs =
                KvContinuationInputs(
                    revision = revision,
                    systemPrompt = systemPrompt,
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
    val newMessagesAsSent = injectSidecar(newMessages, contextSidecars)
    val historyPlan =
        resolveTurnHistoryPlan(
            continuation = continuation,
            newMessagesAsSent = newMessagesAsSent,
            priorTranscriptAsSent = kvState.transcriptAsSent,
        )
    val turnOptions =
        options.copy(
            toolingEnabled = allowToolCall && availableTools.isNotEmpty(),
            activeTools = availableTools,
            systemPrompt = systemPrompt.ifBlank { options.systemPrompt },
        )
    return SingleTurnPlan(
        targetModelType = targetModelType,
        revision = revision,
        continuation = continuation,
        domainHistory = historyPlan.domainHistory,
        prevMessageCount = historyPlan.prevMessageCount,
        turnOptions = turnOptions,
        sessionMessages = sessionMessages,
        contextSidecars = contextSidecars,
        availableTools = availableTools,
        allowToolCall = allowToolCall,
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

private class PreparedLlamaPrompt(
    val targetModelType: ModelType,
    val processedOptions: GenerationOptions,
)

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
private suspend fun prepareLlamaPrompt(
    scope: ProducerScope<InferenceEvent>,
    options: GenerationOptions,
    loggingPort: LoggingPort,
    tag: String,
    downscaleImages: suspend (GenerationOptions, List<String>) -> GenerationOptions,
    prepareEngine: suspend (ProducerScope<InferenceEvent>, ModelType, GenerationOptions) -> Boolean,
    cleanupTempImages: (GenerationOptions, GenerationOptions) -> Unit,
): PreparedLlamaPrompt? {
    // Get model type from options (we'll need to add it to GenerationOptions)
    val targetModelType = options.modelType ?: ModelType.DEFAULT
    val imageUrisToProcess =
        truncateLlamaImageUris(
            options = options,
            loggingPort = loggingPort,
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
