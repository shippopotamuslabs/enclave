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
import com.browntowndev.enclave.application.qualifier.DefaultDispatcher
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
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
    // ENC-943 (LongParameterList, 12 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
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
        private val turnPersistence =
            GenerateChatTurnPersistence(
                activeChatTurnSnapshotPort = activeChatTurnSnapshotPort,
                inferenceLockManager = inferenceLockManager,
                ioDispatcher = ioDispatcher,
                persistAccumulatedMessages = persistAccumulatedMessages,
                extractedUrlTracker = extractedUrlTracker,
                messageRepository = messageRepository,
                embeddingEngine = embeddingEngine,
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

        // ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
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
                    turnPersistence.finalizeTurnPersistence(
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
        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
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
