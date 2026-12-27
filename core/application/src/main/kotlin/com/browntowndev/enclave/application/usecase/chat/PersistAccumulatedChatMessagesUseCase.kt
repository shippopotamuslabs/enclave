package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.MessagePersistenceMapper
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.persistMessageData
import com.browntowndev.enclave.domain.util.suspendRunCatching

internal class PersistAccumulatedChatMessagesUseCase(
    private val chatRepository: ChatPort,
    private val messageRepository: MessagePort,
    private val embeddingEngine: EmbeddingEnginePort,
    private val extractedUrls: Set<String>,
) {
    suspend operator fun invoke(accumulatorManager: ChatGenerationAccumulatorManager) {
        // Apply extracted flags from the tracker before persisting.
        // This ensures the DB write has extracted=true even if the accumulator
        // snapshot was created before the extraction event was processed.
        val extractedUrls = extractedUrls
        if (extractedUrls.isNotEmpty()) {
            accumulatorManager.markWebSearchSourcesExtracted(extractedUrls.toList())
        }

        // An embedding/flag Error must not abort persisting the remaining
        // messages: record the first one, finish the loop and the
        // extracted-flag step, then rethrow it unchanged (ENC-272). Ordinary
        // Exception failures degrade per message as before; cancellation
        // propagates immediately via suspendRunCatching.
        var deferredError: Error? = null

        accumulatorManager.messages.values.forEach { accumulator ->
            val request = MessagePersistenceMapper.fromAccumulator(accumulator)
            chatRepository.persistMessageData(request)
            val content = request.content

            // Generate and save embedding for the assistant message. Embedding
            // failure is degraded (message stays saved without an embedding) and
            // must not be misreported as a persistence failure by callers.
            if (content.isNotBlank()) {
                val embeddingResult =
                    suspendRunCatching {
                        val embedding = embeddingEngine.getEmbedding(content)
                        messageRepository.saveEmbedding(accumulator.messageId, embedding)
                    }
                val embeddingError = embeddingResult.exceptionOrNull()
                if (embeddingError is Error && deferredError == null) {
                    deferredError = embeddingError
                }
                // Exception: degraded — assistant message saved without embedding.
            }
        }

        // Re-apply extracted flags after persisting sources.
        // The extract tool may have called markExtracted before sources were persisted,
        // so the DAO update was a no-op. Now that sources exist in the DB, apply the flags.
        if (extractedUrls.isNotEmpty()) {
            val flagResult =
                suspendRunCatching {
                    chatRepository.markWebSearchSourcesExtracted(extractedUrls.toList())
                }
            val flagError = flagResult.exceptionOrNull()
            if (flagError is Error && deferredError == null) {
                deferredError = flagError
            }
            // Exception: degraded — messages saved; extracted flags may lag
            // until next persist.
        }

        deferredError?.let { throw it }
    }

}
