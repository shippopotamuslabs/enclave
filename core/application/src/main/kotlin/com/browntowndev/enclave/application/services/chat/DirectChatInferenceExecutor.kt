package com.browntowndev.enclave.application.services.chat

import com.browntowndev.enclave.application.port.inference.ChatInferenceExecutorPort
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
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

        private val turnDelegate =
            DirectChatTurnDelegate(
                inferenceRequestPreparer = inferenceRequestPreparer,
                historyRehydrator = historyRehydrator,
                messageRepository = messageRepository,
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
                            turnDelegate.generateWithService(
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
                    if (resolvedConfiguration.isProvided) {
                        executeWithProvidedConfiguration(
                            prompt = prompt,
                            userMessageId = userMessageId,
                            assistantMessageId = assistantMessageId,
                            chatId = chatId,
                            modelType = modelType,
                            resolvedConfiguration = resolvedConfiguration,
                        )
                    } else if (resolvedConfiguration.isLocal) {
                        val localConfigId =
                            resolvedConfiguration.id
                                as? com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
                                ?: throw IllegalStateException(
                                    "Local override configuration must carry a LocalModelConfigurationId " +
                                        "(got ${resolvedConfiguration.id::class.simpleName})",
                                )
                        inferenceFactory.withInferenceServiceForLocalConfig(localConfigId) { service ->
                            emitAll(
                                turnDelegate.generateWithService(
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
                                turnDelegate.generateWithService(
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

        private suspend fun FlowCollector<MessageGenerationState>.executeWithProvidedConfiguration(
            prompt: String,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
            modelType: ModelType,
            resolvedConfiguration: ActiveModelConfiguration,
        ) {
            val providedConfigId =
                resolvedConfiguration.id
                    as? com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
                    ?: throw IllegalStateException(
                        "Provided override configuration must carry a ProvidedModelConfigurationId " +
                            "(got ${resolvedConfiguration.id::class.simpleName})",
                    )
            inferenceFactory.withProvidedServiceForModel(providedConfigId) { service ->
                emitAll(
                    turnDelegate.generateWithService(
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
