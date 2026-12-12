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
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.usecase.chat.ChatHistoryRehydrator
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.application.usecase.chat.InMemoryMonotonicToolActivationStore
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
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
        private val monotonicToolActivation: MonotonicToolActivationPort = InMemoryMonotonicToolActivationStore(),
        private val toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort = NoopToolSearchEmbeddingCachePort,
        private val committedInferencePrompts: CommittedInferencePromptPort = NoopCommittedInferencePromptPort,
        private val onDeviceInferenceCancellation: OnDeviceInferenceCancellationPort =
            NoopOnDeviceInferenceCancellationPort,
        private val allowedExtractUrlStore: AllowedExtractUrlStorePort = DenyAllowedExtractUrlStorePort,
        private val toolArgumentsCodecPort: ToolArgumentsCodecPort,
    ) : ChatInferenceExecutorPort {
        private val historyRehydrator =
            ChatHistoryRehydrator(
                messageRepository = messageRepository,
                committedInferencePrompts = committedInferencePrompts,
            )
        private val inferenceRequestPreparer =
            ChatInferenceRequestPreparer(
                activeModelProvider = activeModelProvider,
                settingsRepository = settingsRepository,
                messageRepository = messageRepository,
                memoriesRepository = memoriesRepository,
                embeddingEnginePort = embeddingEnginePort,
                promptComposer = promptComposer,
                defaultModelRepository = defaultModelRepository,
                mediaProviderRepository = mediaProviderRepository,
                mediaToolDefinitionFactoryPort = mediaToolDefinitionFactoryPort,
                getProviderCapabilitiesUseCase = getProviderCapabilitiesUseCase,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                searchIntentClassifier = searchIntentClassifier,
                toolExecutor = toolExecutor,
                monotonicToolActivation = monotonicToolActivation,
                toolSearchEmbeddingCache = toolSearchEmbeddingCache,
                allowedExtractUrlStore = allowedExtractUrlStore,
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
                } catch (e: InferenceBusyException) {
                    emit(MessageGenerationState.Failed(error = e, modelType = modelType))
                } catch (e: ActiveModelConfigurationDecryptException) {
                    emit(MessageGenerationState.Failed(e, modelType))
                } catch (e: IllegalStateException) {
                    emit(MessageGenerationState.Failed(e, modelType))
                } catch (e: InferenceIOException) {
                    emit(MessageGenerationState.Failed(e, modelType))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emit(MessageGenerationState.Failed(error = e, modelType = modelType))
                } catch (e: Throwable) {
                    emit(MessageGenerationState.Failed(error = RuntimeException(e), modelType = modelType))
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
                } catch (e: InferenceBusyException) {
                    emit(MessageGenerationState.Failed(error = e, modelType = modelType))
                } catch (e: ActiveModelConfigurationDecryptException) {
                    emit(MessageGenerationState.Failed(e, modelType))
                } catch (e: IllegalStateException) {
                    emit(MessageGenerationState.Failed(e, modelType))
                } catch (e: InferenceIOException) {
                    emit(MessageGenerationState.Failed(e, modelType))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emit(MessageGenerationState.Failed(error = e, modelType = modelType))
                } catch (e: Throwable) {
                    emit(MessageGenerationState.Failed(error = RuntimeException(e), modelType = modelType))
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
                val historySnapshot =
                    try {
                        messageRepository.getMessagesForChat(chatId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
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

                if (preparedRequest.preRetrievalSources.isNotEmpty()) {
                    emit(
                        MessageGenerationState.WebSearchSourcesAttached(
                            preparedRequest.preRetrievalSources,
                            modelType,
                        ),
                    )
                }

                try {
                    historyRehydrator(
                        chatId = chatId,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        service = service,
                        historyMessages = historySnapshot,
                    )
                } catch (_: Exception) {
                    // Degraded: proceed without rehydrated history (canon section 10;
                    // the failure surfaces as the turn's own outcome downstream).
                }

                service
                    .sendPrompt(
                        preparedRequest.prompt,
                        preparedRequest.options,
                        closeConversation = false,
                    ).collect { event ->
                        when (event) {
                            is InferenceEvent.EngineLoading -> {
                                emit(MessageGenerationState.EngineLoading(event.modelType))
                            }

                            is InferenceEvent.Processing -> {
                                emit(MessageGenerationState.Processing(event.modelType))
                            }

                            is InferenceEvent.Thinking -> {
                                emit(MessageGenerationState.ThinkingLive(event.chunk, modelType))
                            }

                            is InferenceEvent.PartialResponse -> {
                                emit(MessageGenerationState.GeneratingText(event.chunk, event.modelType))
                            }

                            is InferenceEvent.AnswerStreamBoundary -> {
                                emit(MessageGenerationState.AnswerStreamBoundary(event.modelType))
                            }

                            is InferenceEvent.WebSearchResults -> {
                                emit(MessageGenerationState.WebSearchSourcesAttached(event.sources, event.modelType))
                            }

                            is InferenceEvent.Artifacts -> {
                                emit(MessageGenerationState.ArtifactsAttached(event.artifacts, event.modelType))
                            }

                            is InferenceEvent.Media -> {
                                emit(
                                    MessageGenerationState.MediaAttached(
                                        mediaUris = event.mediaUris,
                                        mediaIds = event.mediaIds,
                                        mediaTypes = event.mediaTypes,
                                        prompts = event.prompts,
                                        modelType = event.modelType,
                                    ),
                                )
                            }

                            is InferenceEvent.CompactionApplied -> Unit

                            is InferenceEvent.PreCompact -> Unit

                            is InferenceEvent.PostCompact -> Unit

                            is InferenceEvent.ToolRepaired -> Unit

                            is InferenceEvent.ModelApiRetryScheduled ->
                                emit(
                                    MessageGenerationState.ModelApiRetryScheduled(
                                        attempt = event.attempt,
                                        maxAttempts = event.maxAttempts,
                                        delayMs = event.delayMs,
                                        modelType = event.modelType,
                                    ),
                                )

                            is InferenceEvent.TelemetryCaptured -> {
                                emit(
                                    MessageGenerationState.TelemetryCaptured(
                                        telemetry = event.telemetry,
                                        modelType = event.modelType,
                                    ),
                                )
                            }

                            is InferenceEvent.Finished -> {
                                emit(MessageGenerationState.Finished(event.modelType))
                            }

                            is InferenceEvent.SafetyBlocked -> {
                                emit(MessageGenerationState.Blocked(event.reason, event.modelType))
                            }

                            is InferenceEvent.Error -> {
                                emit(MessageGenerationState.Failed(event.cause, event.modelType))
                            }
                        }
                    }
            }
    }
