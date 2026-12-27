package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.MessagePersistenceMapper
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.persistMessageData

/**
 * Legacy persist path. Embedding and extracted-flag parity live in the one
 * shared [TurnPersistParity] owner (also used by [TurnSession]); this use
 * case keeps its historical fate for a deferred [Error]: finish every
 * message and the flag step, then rethrow it unchanged (ENC-272).
 */
internal class PersistAccumulatedChatMessagesUseCase(
    private val chatRepository: ChatPort,
    private val messageRepository: MessagePort,
    private val embeddingEngine: EmbeddingEnginePort,
    private val extractedUrls: Set<String>,
) {
    suspend operator fun invoke(accumulatorManager: ChatGenerationAccumulatorManager) {
        // No tracker on this path: the extracted URLs arrive as a snapshot set.
        val parity =
            TurnPersistParity(
                chatPort = chatRepository,
                embeddingEngine = embeddingEngine,
                messagePort = messageRepository,
                extractedUrlTracker = null,
            )
        // Apply extracted flags from the tracker before persisting.
        // This ensures the DB write has extracted=true even if the accumulator
        // snapshot was created before the extraction event was processed.
        parity.syncExtracted(accumulatorManager, extractedUrls)

        // An embedding/flag Error must not abort persisting the remaining
        // messages: record the first one, finish the loop and the
        // extracted-flag step, then rethrow it unchanged (ENC-272). Ordinary
        // Exception failures degrade per message inside the shared parity.
        var deferredError: Error? = null

        accumulatorManager.messages.values.forEach { accumulator ->
            val request = MessagePersistenceMapper.fromAccumulator(accumulator)
            chatRepository.persistMessageData(request)

            // Generate and save embedding for the assistant message. Embedding
            // failure is degraded (message stays saved without an embedding) and
            // must not be misreported as a persistence failure by callers.
            val embeddingError = parity.embedOne(accumulator.messageId, request.content)
            if (embeddingError != null && deferredError == null) {
                deferredError = embeddingError
            }
        }

        // Re-apply extracted flags after persisting sources.
        // The extract tool may have called markExtracted before sources were persisted,
        // so the DAO update was a no-op. Now that sources exist in the DB, apply the flags.
        val flagError = parity.reapplyExtractedFlags(extractedUrls)
        if (flagError != null && deferredError == null) {
            deferredError = flagError
        }
        // Exception: degraded — messages saved; extracted flags may lag
        // until next persist.

        deferredError?.let { throw it }
    }
}
