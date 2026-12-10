package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.MessageId

/**
 * Embedding-regeneration storage operations (ENC-522). Implementations
 * own DAO/vector-table access; the application use case orchestrates
 * which entities need (re-)embedding by content hash.
 */
interface EmbeddingRegenerationStorePort {
    suspend fun allMessageIds(): List<String>

    suspend fun allMemoryIds(): List<String>

    suspend fun allDocumentIds(): List<String>

    suspend fun embeddingHash(entityId: String): String?

    suspend fun recordMessageEmbedding(
        messageId: MessageId,
        embedding: FloatArray,
        contentHash: String,
    )

    suspend fun recordMemoryEmbedding(
        id: String,
        embedding: FloatArray,
        contentHash: String,
    )

    /** Decrypted document JSON text, or null when the document row is missing. */
    suspend fun documentJson(id: String): String?

    suspend fun recordDocumentBlockEmbedding(
        compositeId: String,
        embedding: FloatArray,
        contentHash: String,
    )
}
