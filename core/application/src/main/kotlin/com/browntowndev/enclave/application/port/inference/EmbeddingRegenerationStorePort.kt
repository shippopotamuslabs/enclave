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

    /**
     * Visible text per document block (blank entries preserved so block
     * indices align with composite embedding ids), or null when the document
     * row is missing. Malformed stored JSON throws (ENC-781: wire parsing
     * owned by the adapter, not the use case).
     */
    suspend fun documentBlockTexts(id: String): List<String>?

    suspend fun recordDocumentBlockEmbedding(
        compositeId: String,
        embedding: FloatArray,
        contentHash: String,
    )
}
