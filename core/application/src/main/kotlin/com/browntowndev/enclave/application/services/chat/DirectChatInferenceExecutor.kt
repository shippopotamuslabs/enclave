package com.browntowndev.enclave.application.services.chat

import com.browntowndev.enclave.application.port.inference.ChatInferenceExecutorPort
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.NoopOnDeviceInferenceCancellationPort
import com.browntowndev.enclave.application.port.inference.NoopToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.OnDeviceInferenceCancellationPort
import com.browntowndev.enclave.application.port.inference.PromptComposerPort
import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.media.MediaToolDefinitionFactoryPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.DenyAllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.usecase.chat.ChatHistoryRehydrator
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.application.usecase.chat.TurnContextContributors
import com.browntowndev.enclave.application.usecase.chat.TurnContextDependencies
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.util.concurrent.CancellationException
import javax.inject.Inject

@Suppress("LongParameterList")
/**
 * Executes single-model inference directly in the caller's coroutine scope.
 * This is the fallback implementation when background inference is disabled.
 *
 * Pure Kotlin — no Android framework dependencies. Lives in `:domain`.
 */
open class DirectChatInferenceExecutor
    @Inject
    constructor(
        private val inferenceFactory: InferenceFactoryPort,
        private val activeModelProvider: ActiveModelProviderPort,
        private val messageRepository: MessagePort,
        private val settingsRepository: SettingsPort,
        private val entitlementPort: EntitlementPort,
        private val memoriesRepository: MemoriesPort,
        private val embeddingEnginePort: EmbeddingEnginePort,
        private val promptComposer: PromptComposerPort,
        private val defaultModelRepository: com.browntowndev.enclave.application.port.repository.DefaultModelPort,
        private val mediaProviderRepository: com.browntowndev.enclave.application.port.repository.MediaProviderPort,
        private val mediaToolDefinitionFactoryPort: MediaToolDefinitionFactoryPort,
        private val getProviderCapabilitiesUseCase: com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase,
        private val searchIntentClassifier: SearchIntentClassifierPort,
        private val toolExecutor: ToolExecutorPort,
        private val ioDispatcher: CoroutineDispatcher,
        private val monotonicToolActivation: MonotonicToolActivationPort,
        private val toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort = NoopToolSearchEmbeddingCachePort,
        private val committedInferencePrompts: CommittedInferencePromptPort = NoopCommittedInferencePromptPort,
        private val onDeviceInferenceCancellation: OnDeviceInferenceCancellationPort =
            NoopOnDeviceInferenceCancellationPort,
        private val allowedExtractUrlStore: AllowedExtractUrlStorePort = DenyAllowedExtractUrlStorePort,
        private val toolArgumentsCodecPort: ToolArgumentsCodecPort,
        private val clock: Clock,
    ) : ChatInferenceExecutorPort {
        private val historyRehydrator =
            ChatHistoryRehydrator(
                messageRepository = messageRepository,
                committedInferencePrompts = committedInferencePrompts,
            )
        private val turnContextDependencies =
            TurnContextDependencies(
                memoriesRepository = memoriesRepository,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                toolExecutor = toolExecutor,
                searchIntentClassifier = searchIntentClassifier,
                activeModelProvider = activeModelProvider,
                messageRepository = messageRepository,
                defaultModelRepository = defaultModelRepository,
                mediaProviderRepository = mediaProviderRepository,
                mediaToolDefinitionFactoryPort = mediaToolDefinitionFactoryPort,
                getProviderCapabilitiesUseCase = getProviderCapabilitiesUseCase,
            )
        private val inferenceRequestPreparer =
            ChatInferenceRequestPreparer(
                turnContextDependencies = turnContextDependencies,
                settingsRepository = settingsRepository,
                entitlementPort = entitlementPort,
                embeddingEnginePort = embeddingEnginePort,
                promptComposer = promptComposer,
                searchIntentClassifier = searchIntentClassifier,
                monotonicToolActivation = monotonicToolActivation,
                toolSearchEmbeddingCache = toolSearchEmbeddingCache,
                allowedExtractUrlStore = allowedExtractUrlStore,
                clock = clock,
                turnContextContributors = TurnContextContributors.defaults(dependencies = turnContextDependencies),
            )

        override fun execute(
            prompt: String,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
            userHasImage: Boolean,
            modelType: ModelType,
            backgroundInferenceEnabled: Boolean, // Ignored by direct executor
        ): Flow<MessageGenerationState> =
            flow {
                try {
                    if (userHasImage) {
                        emit(MessageGenerationState.Processing(modelType))
                    }
                    inferenceFactory.withInferenceService(modelType) { service ->
                        emitAll(
                            generateWithService(
                                prompt = prompt,
                                userMessageId = userMessageId,
                                assistantMessageId = assistantMessageId,
                                chatId = chatId,
                                service = service,
                                modelType = modelType,
                            ),
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emitInferenceFailureState(e, modelType)
                }
            }.flowOn(ioDispatcher)

        override fun executeWithOverride(
            prompt: String,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
            userHasImage: Boolean,
            modelOverride: ChatModelOverride,
            resolvedConfiguration: ActiveModelConfiguration,
            backgroundInferenceEnabled: Boolean,
        ): Flow<MessageGenerationState> =
            flow {
                val modelType = ModelType.FAST
                try {
                    if (userHasImage) {
                        emit(MessageGenerationState.Processing(modelType))
                    }
                    if (resolvedConfiguration.isLocal) {
                        val localConfigId =
                            resolvedConfiguration.id
                                as? com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
                                ?: throw IllegalStateException(
                                    "Local override configuration must carry a LocalModelConfigurationId " +
                                        "(got ${resolvedConfiguration.id::class.simpleName})",
                                )
                        inferenceFactory.withInferenceServiceForLocalConfig(localConfigId) { service ->
                            emitAll(
                                generateWithService(
                                    prompt = prompt,
                                    userMessageId = userMessageId,
                                    assistantMessageId = assistantMessageId,
                                    chatId = chatId,
                                    service = service,
                                    modelType = modelType,
                                    explicitConfiguration = resolvedConfiguration,
                                ),
                            )
                        }
                    } else {
                        val configId = resolvedConfiguration.id as ApiModelConfigurationId
                        inferenceFactory.withApiServiceForConfig(configId) { service ->
                            emitAll(
                                generateWithService(
                                    prompt = prompt,
                                    userMessageId = userMessageId,
                                    assistantMessageId = assistantMessageId,
                                    chatId = chatId,
                                    service = service,
                                    modelType = modelType,
                                    explicitConfiguration = resolvedConfiguration,
                                ),
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emitInferenceFailureState(e, modelType)
                }
            }.flowOn(ioDispatcher)

        /**
         * Resolves [modelOverride] via the active-model provider and delegates
         * to [executeWithOverride] (ENC-523): resolution failures surface as
         * a thrown IllegalStateException to the driving collector, matching
         * the former service-side runner behavior.
         */
        fun executeWithResolvedModelOverride(
            prompt: String,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
            userHasImage: Boolean,
            modelOverride: ChatModelOverride,
            backgroundInferenceEnabled: Boolean = false,
        ): Flow<MessageGenerationState> =
            flow {
                val resolvedConfiguration =
                    activeModelProvider.getActiveConfigurationByOverride(modelOverride)
                        ?: throw IllegalStateException(
                            "Override configuration not found for ${modelOverride.displayName}",
                        )
                emitAll(
                    executeWithOverride(
                        prompt = prompt,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        chatId = chatId,
                        userHasImage = userHasImage,
                        modelOverride = modelOverride,
                        resolvedConfiguration = resolvedConfiguration,
                        backgroundInferenceEnabled = backgroundInferenceEnabled,
                    ),
                )
            }.flowOn(ioDispatcher)

        override fun stop() {
            onDeviceInferenceCancellation.cancelActiveGeneration()
        }

        private fun generateWithService(
            prompt: String,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
            service: LlmInferencePort,
            modelType: ModelType,
            explicitConfiguration: ActiveModelConfiguration? = null,
        ): Flow<MessageGenerationState> =
            flow {
                // Load the conversation once per turn and share the snapshot with
                // preparation and rehydration (ENC-641). On failure the consumers
                // fall back to their standalone loads, preserving prior behavior.
                val historySnapshot = loadHistorySnapshot(chatId)
                val preparedRequest =
                    inferenceRequestPreparer(
                        prompt = prompt,
                        chatId = chatId,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        modelType = modelType,
                        explicitConfiguration = explicitConfiguration,
                        historyMessages = historySnapshot,
                    )

                emitPreRetrievalSources(
                    sources = preparedRequest.preRetrievalSources,
                    modelType = modelType,
                )

                rehydrateOrDegrade(
                    chatId = chatId,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                    service = service,
                    historySnapshot = historySnapshot,
                )

                service
                    .sendPrompt(
                        preparedRequest.prompt,
                        preparedRequest.options,
                        closeConversation = false,
                    ).collect { event ->
                        mapEvent(
                            event = event,
                            modelType = modelType,
                        )?.let { emit(it) }
                    }
            }

        /** Loads the turn's conversation once; null on failure so consumers fall back to standalone loads. */
        private suspend fun loadHistorySnapshot(chatId: ChatId): List<Message>? =
            try {
                messageRepository.getMessagesForChat(chatId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

        /** Emits pre-retrieved web sources before the turn streams, when any were gathered. */
        private suspend fun FlowCollector<MessageGenerationState>.emitPreRetrievalSources(
            sources: List<com.browntowndev.enclave.domain.model.chat.WebSearchSource>,
            modelType: ModelType,
        ) {
            if (sources.isNotEmpty()) {
                emit(
                    MessageGenerationState.WebSearchSourcesAttached(
                        sources,
                        modelType,
                    ),
                )
            }
        }

        /** Rehydrates history into the service; ordinary failures degrade to no-history execution. */
        private suspend fun rehydrateOrDegrade(
            chatId: ChatId,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            service: LlmInferencePort,
            historySnapshot: List<Message>?,
        ) {
            try {
                historyRehydrator(
                    chatId = chatId,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                    service = service,
                    historyMessages = historySnapshot,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Degraded: proceed without rehydrated history (canon section 10;
                // the failure surfaces as the turn's own outcome downstream).
            }
        }

        /**
         * Maps one inference event to its generation state (null for internal-only events:
         * compaction lifecycle and tool repair are not surfaced downstream). Thinking
         * chunks carry the turn's [modelType], matching the streamed-turn contract.
         */
        private fun mapEvent(
            event: InferenceEvent,
            modelType: ModelType,
        ): MessageGenerationState? =
            mapLifecycleEvent(
                event = event,
                modelType = modelType,
            ) ?: mapContentEvent(event) ?: mapTerminalEvent(event)

        /** Lifecycle/stream-start events; null when [event] is not one. */
        private fun mapLifecycleEvent(
            event: InferenceEvent,
            modelType: ModelType,
        ): MessageGenerationState? =
            when (event) {
                is InferenceEvent.EngineLoading ->
                    MessageGenerationState.EngineLoading(event.modelType)

                is InferenceEvent.Processing ->
                    MessageGenerationState.Processing(event.modelType)

                is InferenceEvent.Thinking ->
                    MessageGenerationState.ThinkingLive(event.chunk, modelType)

                is InferenceEvent.PartialResponse ->
                    MessageGenerationState.GeneratingText(event.chunk, event.modelType)

                is InferenceEvent.AnswerStreamBoundary ->
                    MessageGenerationState.AnswerStreamBoundary(event.modelType)

                else -> null
            }

        /** Attached-content events (sources, artifacts, media, retry, telemetry); null otherwise. */
        private fun mapContentEvent(event: InferenceEvent): MessageGenerationState? =
            when (event) {
                is InferenceEvent.WebSearchResults ->
                    MessageGenerationState.WebSearchSourcesAttached(event.sources, event.modelType)

                is InferenceEvent.Artifacts ->
                    MessageGenerationState.ArtifactsAttached(event.artifacts, event.modelType)

                is InferenceEvent.Media ->
                    MessageGenerationState.MediaAttached(
                        mediaUris = event.mediaUris,
                        mediaIds = event.mediaIds,
                        mediaTypes = event.mediaTypes,
                        prompts = event.prompts,
                        modelType = event.modelType,
                    )

                is InferenceEvent.ModelApiRetryScheduled ->
                    MessageGenerationState.ModelApiRetryScheduled(
                        attempt = event.attempt,
                        maxAttempts = event.maxAttempts,
                        delayMs = event.delayMs,
                        modelType = event.modelType,
                    )

                is InferenceEvent.TelemetryCaptured ->
                    MessageGenerationState.TelemetryCaptured(
                        telemetry = event.telemetry,
                        modelType = event.modelType,
                    )

                else -> null
            }

        /** Terminal events (finished, blocked, failed); null otherwise. */
        private fun mapTerminalEvent(event: InferenceEvent): MessageGenerationState? =
            when (event) {
                is InferenceEvent.Finished ->
                    MessageGenerationState.Finished(event.modelType)

                is InferenceEvent.SafetyBlocked ->
                    MessageGenerationState.Blocked(event.reason, event.modelType)

                is InferenceEvent.Error ->
                    MessageGenerationState.Failed(event.cause, event.modelType)

                else -> null
            }
    }

/**
 * Single inference-failure mapping shared by every chat execution path:
 * any ordinary Exception becomes terminal Failed carrying the original
 * error; cancellation and Error propagate unchanged (never caught here).
 */
internal suspend fun FlowCollector<MessageGenerationState>.emitInferenceFailureState(
    error: Exception,
    modelType: ModelType,
) {
    emit(MessageGenerationState.Failed(error, modelType))
}
