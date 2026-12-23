package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.application.port.inference.ChatInferenceExecutorPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.PipelineExecutorPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.services.chat.emitInferenceFailureState
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.qualifier.DefaultDispatcher
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.model.telemetry.TelemetryClientBuild
import com.browntowndev.enclave.domain.model.telemetry.TelemetryCostSource
import com.browntowndev.enclave.domain.model.telemetry.TelemetryCostStatus
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderKey
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySourceKind
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetryId
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.util.concurrent.CancellationException
import javax.inject.Inject

/**
 * Use case for generating chat responses.
 *
 * ARCHITECTURE (Real-Time Flow Refactor):
 * 1. Accumulates state internally using ChatGenerationAccumulatorManager.
 * 2. Emits AccumulatedMessages on every state change for real-time UI updates.
 * 3. Persists all accumulated state to DB in a single transaction on completion.
 * 4. Uses buffer(64) for backpressure handling.
 */
open class GenerateChatResponseUseCase
    @Inject
    constructor(
        private val pipelineExecutor: PipelineExecutorPort,
        private val chatRepository: ChatPort,
        private val messageRepository: MessagePort,
        private val activeModelProvider: ActiveModelProviderPort,
        private val extractedUrlTracker: ExtractedUrlTrackerPort,
        private val chatInferenceExecutor: ChatInferenceExecutorPort,
        private val embeddingEngine: EmbeddingEnginePort,
        private val activeChatTurnSnapshotPort: ActiveChatTurnSnapshotPort = NoOpActiveChatTurnSnapshotPort,
        private val inferenceLockManager: InferenceLockManager,
        private val clock: Clock,
        private val ioDispatcher: CoroutineDispatcher,
        @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    ) {
        private val persistAccumulatedMessages =
            PersistAccumulatedChatMessagesUseCase(
                chatRepository = chatRepository,
                messageRepository = messageRepository,
                embeddingEngine = embeddingEngine,
                extractedUrls = extractedUrlTracker.urls,
            )

        open operator fun invoke(
            prompt: String,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
            responseMode: ChatResponseMode,
            backgroundInferenceEnabled: Boolean,
        ): Flow<AccumulatedMessages> =
            flow {
                val userMessage =
                    messageRepository.getMessageById(userMessageId)
                        ?: throw IllegalStateException("User message $userMessageId was not found")

                val mode = responseModeToMode(responseMode)

                val baseFlow =
                    executeResponseMode(
                        responseMode = responseMode,
                        prompt = prompt,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        chatId = chatId,
                        userHasImage = userMessage.content.imageUris.isNotEmpty(),
                        fileAttachments = userMessage.content.fileAttachments,
                        backgroundInferenceEnabled = backgroundInferenceEnabled,
                    )
                val accumulatorManager =
                    ChatGenerationAccumulatorManager(
                        mode = mode,
                        chatId = chatId,
                        userMessageId = userMessageId,
                        defaultAssistantMessageId = assistantMessageId,
                        chatRepository = chatRepository,
                        clock = clock,
                    )
                val flags = TurnProgressFlags()

                // Observe extraction events so the accumulator marks sources as extracted
                // in real time, ensuring the UI shows the “read” indicator during generation
                // and the persisted snapshots carry the correct flag.
                collectAndFinalizeTurn(
                    baseFlow = baseFlow,
                    accumulatorManager = accumulatorManager,
                    flags = flags,
                    mode = mode,
                    backgroundInferenceEnabled = backgroundInferenceEnabled,
                    chatId = chatId,
                    userMessageId = userMessageId,
                    assistantMessageId = assistantMessageId,
                )
            }.buffer(FLOW_BUFFER_SIZE).flowOn(defaultDispatcher)

        private suspend fun FlowCollector<AccumulatedMessages>.collectAndFinalizeTurn(
            baseFlow: Flow<MessageGenerationState>,
            accumulatorManager: ChatGenerationAccumulatorManager,
            flags: TurnProgressFlags,
            mode: Mode,
            backgroundInferenceEnabled: Boolean,
            chatId: ChatId,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
        ) {
            try {
                baseFlow.collect { state ->
                    emit(
                        handleCollectedState(
                            state = state,
                            accumulatorManager = accumulatorManager,
                            flags = flags,
                            backgroundInferenceEnabled = backgroundInferenceEnabled,
                            chatId = chatId,
                            assistantMessageId = assistantMessageId,
                        ),
                    )
                }
            } finally {
                val notSavedSnapshot =
                    finalizeTurnPersistence(
                        accumulatorManager = accumulatorManager,
                        mode = mode,
                        backgroundInferenceEnabled = backgroundInferenceEnabled,
                        terminalSeen = flags.terminalSeen,
                        finishedSeen = flags.finishedSeen,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        chatId = chatId,
                    )
                notSavedSnapshot?.let { snapshot ->
                    if (!backgroundInferenceEnabled) {
                        activeChatTurnSnapshotPort.publish(
                            key = ActiveChatTurnKey(chatId, assistantMessageId),
                            snapshot = snapshot,
                        )
                    }
                    emit(snapshot)
                }
            }
        }

        /**
         * Folds one streamed state into the accumulator: syncs extracted URLs, records
         * terminal/finished progress, publishes the snapshot (foreground only), and
         * returns the accumulated messages to emit.
         */
        private suspend fun handleCollectedState(
            state: MessageGenerationState,
            accumulatorManager: ChatGenerationAccumulatorManager,
            flags: TurnProgressFlags,
            backgroundInferenceEnabled: Boolean,
            chatId: ChatId,
            assistantMessageId: MessageId,
        ): AccumulatedMessages {
            // Apply any URLs that have been extracted since the last emission.
            // The ExtractedUrlTracker is updated by the ExtractToolExecutor when a URL
            // is read, but the accumulator's sources still have extracted=false. We
            // reconcile this here so that snapshots emitted to the ViewModel carry the
            // correct extracted flag in real time.
            syncExtractedUrls(
                accumulatorManager = accumulatorManager,
                urls = extractedUrlTracker.urls,
            )
            flags.observe(state)
            val accumulatedMessages = accumulatorManager.reduce(state)
            if (!backgroundInferenceEnabled) {
                activeChatTurnSnapshotPort.publish(
                    key =
                        ActiveChatTurnKey(
                            chatId = chatId,
                            assistantMessageId = assistantMessageId,
                        ),
                    snapshot = accumulatedMessages,
                )
            }
            return accumulatedMessages
        }

        /** Marks the accumulator's web sources extracted for every URL extracted so far. */
        private fun syncExtractedUrls(
            accumulatorManager: ChatGenerationAccumulatorManager,
            urls: Set<String>,
        ) {
            if (urls.isNotEmpty()) {
                accumulatorManager.markWebSearchSourcesExtracted(urls.toList())
            }
        }

        /** Terminal/finished progress observed while streaming a turn. */
        private class TurnProgressFlags {
            var terminalSeen = false
            var finishedSeen = false

            fun observe(state: MessageGenerationState) {
                if (state.isTerminal) {
                    terminalSeen = true
                }
                if (state is MessageGenerationState.Finished) {
                    finishedSeen = true
                }
            }
        }

        /**
         * Final-turn persistence, run from the flow's finally under
         * NonCancellable. Returns the completed-but-not-saved snapshot when
         * persistence failed for a successful (Finished) turn, else null.
         * The device lock is always released here. Ordinary reconciliation
         * failures degrade to persisting the local accumulators as-is;
         * cancellation propagates, and a persistence Error is rethrown
         * unchanged instead of being misreported as not-saved.
         */
        private suspend fun finalizeTurnPersistence(
            accumulatorManager: ChatGenerationAccumulatorManager,
            mode: Mode,
            backgroundInferenceEnabled: Boolean,
            terminalSeen: Boolean,
            finishedSeen: Boolean,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
        ): AccumulatedMessages? {
            var notSavedSnapshot: AccumulatedMessages? = null
            try {
                withContext(NonCancellable + ioDispatcher) {
                    if (!shouldSkipFinalPersistenceForBackgroundCancellation(
                            mode = mode,
                            backgroundInferenceEnabled = backgroundInferenceEnabled,
                            terminalSeen = terminalSeen,
                        )
                    ) {
                        val activeTurnKey =
                            ActiveChatTurnKey(
                                chatId = chatId,
                                assistantMessageId = assistantMessageId,
                            )

                        // Ordinary reconciliation failures degrade; Error and
                        // cancellation propagate unchanged.
                        reconcileDegraded {
                            reconcileArtifactAndMedia(
                                accumulatorManager = accumulatorManager,
                                activeTurnKey = activeTurnKey,
                            )
                        }

                        accumulatorManager.markIncompleteAsCancelled()

                        reconcileDegraded {
                            reconcileSnapshot(
                                accumulatorManager = accumulatorManager,
                                activeTurnKey = activeTurnKey,
                            )
                        }

                        notSavedSnapshot =
                            persistTurn(
                                accumulatorManager = accumulatorManager,
                                finishedSeen = finishedSeen,
                                userMessageId = userMessageId,
                            )
                    }
                }
            } finally {
                if (!backgroundInferenceEnabled) {
                    inferenceLockManager.forceReleaseOnDeviceLock()
                }
            }
            return notSavedSnapshot
        }

        /** Runs [block], degrading ordinary failures; Error (and cancellation) propagate unchanged. */
        private suspend fun reconcileDegraded(block: suspend () -> Unit) {
            val error = suspendRunCatching(block).exceptionOrNull() ?: return
            if (error is Error) throw error
        }

        /**
         * Reconciles artifacts/media from the snapshot port before persisting.
         * Artifacts are attached out-of-band via the port, so the local
         * accumulator manager might not have them.
         */
        private suspend fun reconcileArtifactAndMedia(
            accumulatorManager: ChatGenerationAccumulatorManager,
            activeTurnKey: ActiveChatTurnKey,
        ) {
            val finalSnapshot = activeChatTurnSnapshotPort.getSnapshot(activeTurnKey)
            finalSnapshot?.messages?.forEach { (_, snapshot) ->
                if (snapshot.artifacts.isNotEmpty()) {
                    accumulatorManager.reduce(
                        MessageGenerationState.ArtifactsAttached(
                            artifacts = snapshot.artifacts,
                            modelType = snapshot.modelType,
                        ),
                    )
                }
                if (snapshot.generatedMediaUris.isNotEmpty()) {
                    accumulatorManager.reduce(
                        MessageGenerationState.MediaAttached(
                            mediaUris = snapshot.generatedMediaUris,
                            mediaIds = snapshot.generatedMediaAssetIds,
                            mediaTypes = snapshot.generatedMediaTypes,
                            prompts = snapshot.generatedMediaPrompts,
                            modelType = snapshot.modelType,
                        ),
                    )
                }
            }
        }

        /**
         * Reconciles with the final snapshot from the port to capture any out-of-band
         * events like artifact attachments that didn't come through the flow.
         */
        private suspend fun reconcileSnapshot(
            accumulatorManager: ChatGenerationAccumulatorManager,
            activeTurnKey: ActiveChatTurnKey,
        ) {
            val snapshot = activeChatTurnSnapshotPort.getSnapshot(activeTurnKey)
            if (snapshot != null) {
                accumulatorManager.reconcileWithSnapshot(snapshot)
            }
        }

        /**
         * Persists the accumulated turn and returns the completed-but-not-saved snapshot
         * when a Finished turn failed to persist (else null). On success the extracted-URL
         * tracker clears; a persistence Error propagates unchanged. Failed/Blocked/
         * cancelled-incomplete turns attempt the persist but keep their semantics.
         */
        private suspend fun persistTurn(
            accumulatorManager: ChatGenerationAccumulatorManager,
            finishedSeen: Boolean,
            userMessageId: MessageId,
        ): AccumulatedMessages? {
            val persistenceError =
                suspendRunCatching { persistAccumulatedMessages(accumulatorManager) }
                    .exceptionOrNull()

            return when {
                persistenceError == null -> {
                    // Messages saved. User-message embedding failure is
                    // degraded (tolerated) and is not a persistence failure.
                    saveUserEmbeddingIfPresent(userMessageId)
                    extractedUrlTracker.clear()
                    null
                }

                persistenceError is Error -> {
                    // Messages may already be saved (e.g. embedding
                    // Error after the DB write): never misreport as
                    // not-saved; propagate the Error unchanged.
                    throw persistenceError
                }

                finishedSeen -> accumulatorManager.markCompletedButNotSaved()
                else -> null
            }
        }

        /** Embeds the user message when present with text; failure is degraded (tolerated). */
        private suspend fun saveUserEmbeddingIfPresent(userMessageId: MessageId) {
            suspendRunCatching {
                val userMessage = messageRepository.getMessageById(userMessageId)
                if (userMessage != null && userMessage.content.text.isNotBlank()) {
                    val embedding = embeddingEngine.getEmbedding(userMessage.content.text)
                    messageRepository.saveEmbedding(userMessageId, embedding)
                }
            }
        }

        private fun responseModeToMode(responseMode: ChatResponseMode): Mode =
            when (responseMode) {
                ChatResponseMode.Fast -> Mode.FAST
                ChatResponseMode.Thinking -> Mode.THINKING
                ChatResponseMode.Council -> Mode.COUNCIL
                is ChatResponseMode.Other -> Mode.OTHER
            }

        private fun executeResponseMode(
            responseMode: ChatResponseMode,
            prompt: String,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
            userHasImage: Boolean,
            fileAttachments: List<com.browntowndev.enclave.domain.model.chat.FileAttachment>,
            backgroundInferenceEnabled: Boolean,
        ): Flow<MessageGenerationState> =
            when (responseMode) {
                ChatResponseMode.Fast ->
                    executeSingleModelMode(
                        prompt = prompt,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        chatId = chatId,
                        userHasImage = userHasImage,
                        modelType = ModelType.FAST,
                        backgroundInferenceEnabled = backgroundInferenceEnabled,
                    )

                ChatResponseMode.Thinking ->
                    executeSingleModelMode(
                        prompt = prompt,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        chatId = chatId,
                        userHasImage = userHasImage,
                        modelType = ModelType.THINKING,
                        backgroundInferenceEnabled = backgroundInferenceEnabled,
                    )

                ChatResponseMode.Council ->
                    executeCrewMode(
                        prompt = prompt,
                        chatId = chatId,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        userHasImage = userHasImage,
                        fileAttachments = fileAttachments,
                    )

                is ChatResponseMode.Other ->
                    executeOverrideMode(
                        modelOverride = responseMode.modelOverride,
                        prompt = prompt,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        chatId = chatId,
                        userHasImage = userHasImage,
                        backgroundInferenceEnabled = backgroundInferenceEnabled,
                    )
            }

        private fun executeOverrideMode(
            modelOverride: ChatModelOverride,
            prompt: String,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
            userHasImage: Boolean,
            backgroundInferenceEnabled: Boolean,
        ): Flow<MessageGenerationState> =
            flow {
                val config =
                    activeModelProvider.getActiveConfigurationByOverride(modelOverride)
                        ?: run {
                            emit(
                                MessageGenerationState.Failed(
                                    IllegalStateException(
                                        "Override configuration not found for ${modelOverride.displayName}",
                                    ),
                                    ModelType.FAST,
                                ),
                            )
                            return@flow
                        }
                emit(
                    overrideTelemetryState(
                        config = config,
                        assistantMessageId = assistantMessageId,
                        chatId = chatId,
                    ),
                )
                emitAll(
                    chatInferenceExecutor.executeWithOverride(
                        prompt = prompt,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        chatId = chatId,
                        userHasImage = userHasImage,
                        modelOverride = modelOverride,
                        resolvedConfiguration = config,
                        backgroundInferenceEnabled = backgroundInferenceEnabled,
                    ),
                )
            }

        private fun overrideTelemetryState(
            config: ActiveModelConfiguration,
            assistantMessageId: MessageId,
            chatId: ChatId,
        ): MessageGenerationState.TelemetryCaptured =
            MessageGenerationState.TelemetryCaptured(
                telemetry =
                    TurnTelemetry(
                        id = TurnTelemetryId("override-${config.id.value}"),
                        messageId = assistantMessageId,
                        chatId = chatId,
                        sequenceIndex = 0,
                        providerKey = TelemetryProviderKey.OTHER,
                        providerLabel = config.name,
                        modelId = config.modelId,
                        modelLabel = config.name,
                        sourceKind =
                            if (config.isLocal) {
                                TelemetrySourceKind.LOCAL
                            } else {
                                TelemetrySourceKind.REMOTE
                            },
                        requestStartedAtMs = 0L,
                        firstOutputTokenAtMs = null,
                        completedAtMs = null,
                        inputTokens = null,
                        outputTokens = null,
                        reasoningTokens = null,
                        cachedInputTokens = null,
                        cacheReadInputTokens = null,
                        cacheWriteInputTokens = null,
                        cacheCreationInputTokens = null,
                        costUsd = null,
                        costStatus = TelemetryCostStatus.UNAVAILABLE,
                        costSource = TelemetryCostSource.NOT_AVAILABLE,
                        clientBuild = TelemetryClientBuild("", 0L, 1),
                    ),
                modelType = ModelType.FAST,
            )

        private fun executeSingleModelMode(
            prompt: String,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            chatId: ChatId,
            userHasImage: Boolean,
            modelType: ModelType,
            backgroundInferenceEnabled: Boolean,
        ): Flow<MessageGenerationState> =
            chatInferenceExecutor.execute(
                prompt = prompt,
                userMessageId = userMessageId,
                assistantMessageId = assistantMessageId,
                chatId = chatId,
                userHasImage = userHasImage,
                modelType = modelType,
                backgroundInferenceEnabled = backgroundInferenceEnabled,
            )

        private fun executeCrewMode(
            prompt: String,
            chatId: ChatId,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            userHasImage: Boolean,
            fileAttachments: List<com.browntowndev.enclave.domain.model.chat.FileAttachment>,
        ): Flow<MessageGenerationState> =
            flow {
                try {
                    if (userHasImage) {
                        emit(MessageGenerationState.Processing(ModelType.MAIN))
                    }
                    val apiVisionConfigured =
                        activeModelProvider
                            .getActiveConfiguration(ModelType.VISION)
                            ?.let { config -> config.isLocal == false && config.isMultimodal }
                            ?: false
                    val crewPrompt =
                        prepareChatPrompt(
                            prompt = prompt,
                            hasImageContext = userHasImage,
                            imageHandling = if (userHasImage && apiVisionConfigured) ChatImageHandling.TOOL else ChatImageHandling.NONE,
                            fileAttachments = fileAttachments,
                        )

                    emitAll(
                        pipelineExecutor.executePipeline(
                            chatId = chatId.value,
                            userMessage = crewPrompt,
                            userMessageId = userMessageId,
                            assistantMessageId = assistantMessageId,
                            toolingEnabled = userHasImage && apiVisionConfigured,
                        ),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emitInferenceFailureState(e, ModelType.MAIN)
                }
            }

        private fun shouldSkipFinalPersistenceForBackgroundCancellation(
            mode: Mode,
            backgroundInferenceEnabled: Boolean,
            terminalSeen: Boolean,
        ): Boolean = mode == Mode.COUNCIL || (backgroundInferenceEnabled && !terminalSeen)

        private companion object {
            private const val FLOW_BUFFER_SIZE = 64
        }
    }

private object NoOpActiveChatTurnSnapshotPort : ActiveChatTurnSnapshotPort {
    override fun observe(key: ActiveChatTurnKey): Flow<AccumulatedMessages?> = flowOf(null)

    override suspend fun publish(
        key: ActiveChatTurnKey,
        snapshot: AccumulatedMessages,
    ) = Unit

    override suspend fun markWebSearchSourcesExtracted(
        key: ActiveChatTurnKey,
        urls: List<String>,
    ) = Unit

    override suspend fun attachArtifact(
        key: ActiveChatTurnKey,
        assistantMessageId: MessageId,
        artifact: com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest,
    ) = Unit

    override suspend fun attachMedia(
        key: ActiveChatTurnKey,
        assistantMessageId: MessageId,
        mediaUris: List<String>,
        mediaIds: List<String>,
        mediaTypes: List<String>,
        prompts: List<String>,
    ) = Unit

    override suspend fun acknowledgeHandoff(key: ActiveChatTurnKey) = Unit

    override suspend fun clear(key: ActiveChatTurnKey) = Unit

    override suspend fun getSnapshot(key: ActiveChatTurnKey): AccumulatedMessages? = null
}
