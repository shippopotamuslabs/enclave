package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import kotlinx.coroutines.CancellationException
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import javax.inject.Inject

class ChatGenerationProgressPersister
    @Inject
    constructor(
        private val chatRepository: ChatPort,
        private val messageRepository: MessagePort,
        private val embeddingEngine: EmbeddingEnginePort,
        private val extractedUrlTracker: ExtractedUrlTrackerPort,
    ) {
        fun startSession(
            mode: Mode,
            chatId: ChatId,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
        ): ChatGenerationProgressSession {
            val accumulatorManager =
                ChatGenerationAccumulatorManager(
                    mode = mode,
                    chatId = chatId,
                    userMessageId = userMessageId,
                    defaultAssistantMessageId = assistantMessageId,
                    chatRepository = chatRepository,
                )
            return ChatGenerationProgressSession(
                accumulatorManager = accumulatorManager,
                chatRepository = chatRepository,
                messageRepository = messageRepository,
                embeddingEngine = embeddingEngine,
                extractedUrlTracker = extractedUrlTracker,
            )
        }
    }

class ChatGenerationProgressSession internal constructor(
    private val accumulatorManager: ChatGenerationAccumulatorManager,
    private val chatRepository: ChatPort,
    private val messageRepository: MessagePort,
    private val embeddingEngine: EmbeddingEnginePort,
    private val extractedUrlTracker: ExtractedUrlTrackerPort,
) {
    suspend fun applyState(state: MessageGenerationState): AccumulatedMessages {
        markExtractedSources()
        var accumulatedMessages = accumulatorManager.reduce(state)
        if (state is MessageGenerationState.WebSearchSourcesAttached && state.sources.isNotEmpty()) {
            chatRepository.persistWebSearchSources(
                messageId = state.sources.first().messageId,
                sources = state.sources,
            )
        }
        // CompletedButNotSaved is terminal but already known unsaved: never re-persist it.
        if (state.isTerminal && state !is MessageGenerationState.CompletedButNotSaved) {
            if (persistOrMarkNotSaved()) {
                extractedUrlTracker.clear()
            } else {
                accumulatedMessages = accumulatorManager.toMessagesState()
            }
        }
        return accumulatedMessages
    }

    fun accumulatedMessages(): AccumulatedMessages = accumulatorManager.toMessagesState()

    suspend fun flush(markIncompleteAsCancelled: Boolean) {
        if (markIncompleteAsCancelled) {
            accumulatorManager.markIncompleteAsCancelled()
            if (persistOrMarkNotSaved()) {
                extractedUrlTracker.clear()
            }
            return
        }

        if (accumulatorManager.messages.isEmpty()) return
        if (accumulatorManager.messages.values.any { accumulator -> !accumulator.isComplete }) return

        markExtractedSources()
        if (persistOrMarkNotSaved()) {
            extractedUrlTracker.clear()
        }
    }

    /**
     * Persists accumulated messages. On failure (other than cancellation, which
     * propagates) marks the turn [MessageGenerationState.CompletedButNotSaved]
     * instead of losing the failure silently. Returns true when saved.
     * Embedding-only failures are already degraded inside the persist use case.
     */
    private suspend fun persistOrMarkNotSaved(): Boolean {
        try {
            persistAccumulatedMessages()
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val modelType =
                accumulatorManager.messages.values.firstOrNull()?.modelType ?: return false
            accumulatorManager.reduce(MessageGenerationState.CompletedButNotSaved(modelType, e))
            return false
        } catch (t: Throwable) {
            t.propagate()
        }
    }

    private suspend fun persistAccumulatedMessages() {
        PersistAccumulatedChatMessagesUseCase(
            chatRepository = chatRepository,
            messageRepository = messageRepository,
            embeddingEngine = embeddingEngine,
            extractedUrls = extractedUrlTracker.urls,
        )(accumulatorManager)
    }

    private fun markExtractedSources() {
        val extractedUrls = extractedUrlTracker.urls
        if (extractedUrls.isNotEmpty()) {
            accumulatorManager.markWebSearchSourcesExtracted(extractedUrls.toList())
        }
    }
}

private fun Throwable.propagate(): Nothing = throw this
