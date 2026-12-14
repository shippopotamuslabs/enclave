package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.util.Clock
import javax.inject.Inject

class ChatGenerationProgressPersister
    @Inject
    constructor(
        private val chatRepository: ChatPort,
        private val messageRepository: MessagePort,
        private val embeddingEngine: EmbeddingEnginePort,
        private val extractedUrlTracker: ExtractedUrlTrackerPort,
        private val clock: Clock,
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
                    clock = clock,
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
    private var successfulTerminalSeen = false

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
            successfulTerminalSeen = state is MessageGenerationState.Finished
            if (persistOrMarkNotSaved(markNotSaved = successfulTerminalSeen)) {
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
            // Cancelled turns keep their cancellation semantics: a persist
            // failure must not re-report them as completed-but-not-saved.
            if (persistOrMarkNotSaved(markNotSaved = false)) {
                extractedUrlTracker.clear()
            }
            return
        }

        if (accumulatorManager.messages.isEmpty()) return
        if (accumulatorManager.messages.values.any { accumulator -> !accumulator.isComplete }) return

        markExtractedSources()
        if (persistOrMarkNotSaved(markNotSaved = successfulTerminalSeen)) {
            extractedUrlTracker.clear()
        }
    }

    /**
     * Persists accumulated messages. On an ordinary failure marks the turn
     * completed-but-not-saved (only when [markNotSaved], i.e. generation
     * itself succeeded) instead of losing the failure silently. Returns
     * true when saved. Cancellation propagates; Error propagates unchanged
     * (never caught here). Embedding-only failures are already degraded
     * inside the persist use case.
     */
    private suspend fun persistOrMarkNotSaved(markNotSaved: Boolean): Boolean {
        val error =
            suspendRunCatching { persistAccumulatedMessages() }
                .exceptionOrNull() ?: return true
        if (error is Error) throw error
        if (markNotSaved) {
            accumulatorManager.markCompletedButNotSaved()
        }
        return false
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
