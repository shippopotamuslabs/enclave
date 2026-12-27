package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.MessagePersistenceMapper
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.util.suspendRunCatching

/**
 * One shared owner of post-persist parity, used by both [TurnSession] and
 * the legacy `PersistAccumulatedChatMessagesUseCase`: extracted-flag sync
 * before the terminal write, early web-source persistence, per-message
 * embeddings after a successful persist, extracted-flag re-application now
 * that source rows exist, and the tracker clear.
 *
 * Ordinary Exception failures degrade per step. An [Error] is captured and
 * returned as the deferred error so the caller decides its fate: the legacy
 * use case rethrows it unchanged; [TurnSession] degrades it because the
 * settle outcome has already committed and published. Cancellation always
 * propagates via [suspendRunCatching].
 */
internal class TurnPersistParity(
    private val chatPort: ChatPort,
    private val embeddingEngine: EmbeddingEnginePort,
    private val messagePort: MessagePort,
    private val extractedUrlTracker: ExtractedUrlTrackerPort?,
) {
    fun syncExtracted(
        accumulatorManager: ChatGenerationAccumulatorManager,
        urls: Collection<String>,
    ) {
        if (urls.isNotEmpty()) {
            accumulatorManager.markWebSearchSourcesExtracted(urls.toList())
        }
    }

    fun syncExtracted(accumulatorManager: ChatGenerationAccumulatorManager) {
        syncExtracted(accumulatorManager, extractedUrlTracker?.urls.orEmpty())
    }

    /** Sources persist as soon as they are known, without waiting for the terminal write. */
    suspend fun persistSourcesEarly(state: MessageGenerationState) {
        if (state is MessageGenerationState.WebSearchSourcesAttached && state.sources.isNotEmpty()) {
            chatPort.persistWebSearchSources(
                messageId = state.sources.first().messageId,
                sources = state.sources,
            )
        }
    }

    /**
     * Embeds one already-sanitized [content] and saves it. Returns the
     * deferred [Error] when embedding failed fatally; an ordinary Exception
     * degrades to null (the message stays saved without an embedding).
     */
    suspend fun embedOne(
        messageId: MessageId,
        content: String,
    ): Error? {
        if (content.isBlank()) return null
        val error =
            suspendRunCatching {
                val embedding = embeddingEngine.getEmbedding(content)
                messagePort.saveEmbedding(messageId, embedding)
            }.exceptionOrNull()
        return error as? Error
    }

    /** Re-applies extracted flags now that source rows exist. Returns the deferred [Error], if any. */
    suspend fun reapplyExtractedFlags(urls: Collection<String>): Error? {
        if (urls.isEmpty()) return null
        val error =
            suspendRunCatching {
                chatPort.markWebSearchSourcesExtracted(urls.toList())
            }.exceptionOrNull()
        return error as? Error
    }

    /**
     * Session post-persist parity over a committed [payload]: embeds every
     * message, re-applies extracted flags, and clears the tracker only when
     * nothing was deferred. The deferred [Error] is returned, never thrown;
     * the session degrades it because the outcome already committed.
     */
    suspend fun run(payload: List<MessageSnapshot>): Error? {
        var deferredError: Error? = null
        payload.forEach { snapshot ->
            val content = MessagePersistenceMapper.sanitizePersistedContent(snapshot.content)
            val error = embedOne(snapshot.messageId, content)
            if (error != null && deferredError == null) {
                deferredError = error
            }
        }
        val flagError = reapplyExtractedFlags(extractedUrlTracker?.urls.orEmpty())
        if (deferredError == null) {
            deferredError = flagError
        }
        if (deferredError == null) {
            extractedUrlTracker?.clear()
        }
        return deferredError
    }
}
