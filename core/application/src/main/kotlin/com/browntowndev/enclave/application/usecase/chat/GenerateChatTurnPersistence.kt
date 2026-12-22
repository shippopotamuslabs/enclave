package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class GenerateChatTurnPersistence(
    private val activeChatTurnSnapshotPort: ActiveChatTurnSnapshotPort,
    private val inferenceLockManager: InferenceLockManager,
    private val ioDispatcher: CoroutineDispatcher,
    private val persistAccumulatedMessages: PersistAccumulatedChatMessagesUseCase,
    private val extractedUrlTracker: ExtractedUrlTrackerPort,
    private val messageRepository: MessagePort,
    private val embeddingEngine: EmbeddingEnginePort,
) {
    /**
     * Final-turn persistence, run from the flow's finally under
     * NonCancellable. Returns the completed-but-not-saved snapshot when
     * persistence failed for a successful (Finished) turn, else null.
     * The device lock is always released here. Ordinary reconciliation
     * failures degrade to persisting the local accumulators as-is;
     * cancellation propagates, and a persistence Error is rethrown
     * unchanged instead of being misreported as not-saved.
     */
    // ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal suspend fun finalizeTurnPersistence(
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

    /**
     * Reconciles artifacts/media from the snapshot port before persisting.
     * Artifacts are attached out-of-band via the port, so the local
     * accumulator manager might not have them.
     */
    internal suspend fun reconcileArtifactAndMedia(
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
    internal suspend fun reconcileSnapshot(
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
    internal suspend fun persistTurn(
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
    internal suspend fun saveUserEmbeddingIfPresent(userMessageId: MessageId) {
        suspendRunCatching {
            val userMessage = messageRepository.getMessageById(userMessageId)
            if (userMessage != null && userMessage.content.text.isNotBlank()) {
                val embedding = embeddingEngine.getEmbedding(userMessage.content.text)
                messageRepository.saveEmbedding(userMessageId, embedding)
            }
        }
    }
}
