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
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.qualifier.DefaultDispatcher
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Use case for generating chat responses.
 *
 * Two driver shapes share one flow contract:
 *  - Foreground single-model turns run in-process through a [TurnSession],
 *    the sole phase writer, persister, and snapshot publisher, exactly
 *    like the service driver in `ChatInferenceService`.
 *  - Background and council invocations only hand the turn to a
 *    foreground service (which owns its own [TurnSession]); this use
 *    case forwards bus states into a local accumulator for flow
 *    emissions and persists only a terminal state the handoff itself
 *    emitted (a service-start failure), never the service-owned turn.
 */
open class GenerateChatResponseUseCase
    // ENC-943 (LongParameterList, 14 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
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
        private val turnSessionFactory: TurnSessionFactory,
        private val turnSessionRegistry: TurnSessionRegistry,
    ) {
        private val persistAccumulatedMessages =
            PersistAccumulatedChatMessagesUseCase(
                chatRepository = chatRepository,
                messageRepository = messageRepository,
                embeddingEngine = embeddingEngine,
                extractedUrls = extractedUrlTracker.urls,
            )

        private val responseModeExecutor =
            GenerateChatResponseModeExecutor(
                activeModelProvider = activeModelProvider,
                chatInferenceExecutor = chatInferenceExecutor,
                pipelineExecutor = pipelineExecutor,
            )

        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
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
                    responseModeExecutor.executeResponseMode(
                        responseMode = responseMode,
                        prompt = prompt,
                        userMessageId = userMessageId,
                        assistantMessageId = assistantMessageId,
                        chatId = chatId,
                        userHasImage = userMessage.content.imageUris.isNotEmpty(),
                        fileAttachments = userMessage.content.fileAttachments,
                        backgroundInferenceEnabled = backgroundInferenceEnabled,
                    )

                if (isSessionOwned(mode, backgroundInferenceEnabled)) {
                    collectSessionTurn(baseFlow, mode, chatId, userMessageId, assistantMessageId)
                } else {
                    collectHandoffTurn(baseFlow, mode, backgroundInferenceEnabled, chatId, userMessageId, assistantMessageId)
                }
            }.buffer(FLOW_BUFFER_SIZE).flowOn(defaultDispatcher)

        private fun isSessionOwned(
            mode: Mode,
            backgroundInferenceEnabled: Boolean,
        ): Boolean = !backgroundInferenceEnabled && mode != Mode.COUNCIL

        // ENC-943 (LongParameterList, 5 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        private suspend fun FlowCollector<AccumulatedMessages>.collectSessionTurn(
            baseFlow: Flow<MessageGenerationState>,
            mode: Mode,
            chatId: ChatId,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
        ) {
            val key = ActiveChatTurnKey(chatId, assistantMessageId)
            val session =
                turnSessionFactory.start(
                    mode = mode,
                    key = key,
                    userMessageId = userMessageId,
                    primaryModelType = ModelType.DEFAULT,
                )
            // Invariant: after execute settles, a changed final snapshot is
            // emitted once more (stream-end and not-saved settles land after
            // the last collected state).
            try {
                var lastEmitted: AccumulatedMessages? = null
                turnSessionRegistry.runRegistered(session) {
                    baseFlow.collect { state ->
                        applyGenerationState(state)
                        currentSnapshot().also { snapshot ->
                            lastEmitted = snapshot
                            emit(snapshot)
                        }
                    }
                }
                val settled = session.currentSnapshot()
                if (settled != lastEmitted) {
                    emit(settled)
                }
            } finally {
                inferenceLockManager.forceReleaseOnDeviceLock()
            }
        }

        // Invariant: the service session is the sole persister/publisher; a
        // terminal state here means the handoff itself failed (e.g. rejected
        // service start), so that terminal row persists below. Council turns
        // never persist here.
        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        private suspend fun FlowCollector<AccumulatedMessages>.collectHandoffTurn(
            baseFlow: Flow<MessageGenerationState>,
            mode: Mode,
            backgroundInferenceEnabled: Boolean,
            chatId: ChatId,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
        ) {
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
            try {
                baseFlow.collect { state ->
                    syncExtractedUrls(
                        accumulatorManager = accumulatorManager,
                        urls = extractedUrlTracker.urls,
                    )
                    flags.observe(state)
                    emit(accumulatorManager.reduce(state))
                }
            } finally {
                val notSavedSnapshot =
                    if (mode == Mode.COUNCIL) {
                        null
                    } else {
                        persistHandoffTerminal(
                            accumulatorManager = accumulatorManager,
                            flags = flags,
                            userMessageId = userMessageId,
                            chatId = chatId,
                            assistantMessageId = assistantMessageId,
                        )
                    }
                if (!backgroundInferenceEnabled) {
                    inferenceLockManager.forceReleaseOnDeviceLock()
                }
                notSavedSnapshot?.let { emit(it) }
            }
        }

        // ENC-943 (LongParameterList, 5 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        private suspend fun persistHandoffTerminal(
            accumulatorManager: ChatGenerationAccumulatorManager,
            flags: TurnProgressFlags,
            userMessageId: MessageId,
            chatId: ChatId,
            assistantMessageId: MessageId,
        ): AccumulatedMessages? {
            if (!flags.terminalSeen) return null
            // The whole finalize runs NonCancellable: collector cancellation
            // must not skip the reconcile, persist, embedding, or tracker clear.
            return withContext(NonCancellable + ioDispatcher) {
                val activeTurnKey = ActiveChatTurnKey(chatId, assistantMessageId)
                // Artifacts/media attach out-of-band via the snapshot port, so
                // the local accumulator may not have them; reconcile degrades
                // on ordinary failure (Error propagates).
                reconcileDegraded {
                    reconcileArtifactAndMedia(accumulatorManager, activeTurnKey)
                }
                reconcileDegraded {
                    reconcileSnapshot(accumulatorManager, activeTurnKey)
                }
                val persistenceError =
                    suspendRunCatching { persistAccumulatedMessages(accumulatorManager) }
                        .exceptionOrNull()
                when {
                    persistenceError == null -> {
                        saveUserEmbeddingIfPresent(userMessageId)
                        extractedUrlTracker.clear()
                        null
                    }

                    persistenceError is Error -> throw persistenceError
                    flags.finishedSeen -> accumulatorManager.markCompletedButNotSaved()
                    else -> null
                }
            }
        }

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

        private suspend fun reconcileSnapshot(
            accumulatorManager: ChatGenerationAccumulatorManager,
            activeTurnKey: ActiveChatTurnKey,
        ) {
            val snapshot = activeChatTurnSnapshotPort.getSnapshot(activeTurnKey)
            if (snapshot != null) {
                accumulatorManager.reconcileWithSnapshot(snapshot)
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

        /** Terminal/finished progress observed while streaming a handoff turn. */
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
