package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.sqlite.db.SimpleSQLiteQuery
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationStorePort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDao
import com.browntowndev.enclave.domain.model.chat.MessageId
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

/** [EmbeddingRegenerationStorePort] adapter backed by Room DAOs. */
@Singleton
class EmbeddingRegenerationStoreAdapter
    // Hilt DI constructor: each parameter is a distinct DAO/port dependency.
    @Inject
    constructor(
        private val messageDao: MessageDao,
        private val memoriesDao: MemoriesDao,
        private val embeddingDao: EmbeddingDao,
        private val messageRepository: MessagePort,
    ) : EmbeddingRegenerationStorePort {
        override suspend fun allMessageIds(): List<String> = messageDao.getAllIds().map { it.value }

        override suspend fun allMemoryIds(): List<String> = memoriesDao.getAllIds()

        override suspend fun embeddingHash(entityId: String): String? = embeddingDao.getEmbeddingMetadata(entityId)?.contentHash

        override suspend fun recordMessageEmbedding(
            messageId: MessageId,
            embedding: FloatArray,
            contentHash: String,
        ) {
            messageRepository.saveEmbedding(messageId, embedding)
            embeddingDao.insertEmbeddingMetadata(EmbeddingEntity(messageId.value, contentHash))
        }

        override suspend fun recordMemoryEmbedding(
            id: String,
            embedding: FloatArray,
            contentHash: String,
        ) {
            val vectorBlob = floatArrayToByteArray(embedding)
            embeddingDao.replaceEmbedding(
                SimpleSQLiteQuery(
                    "DELETE FROM memory_embeddings WHERE id = ?",
                    arrayOf(id),
                ),
                SimpleSQLiteQuery(
                    "INSERT INTO memory_embeddings (id, vector) VALUES (?, ?)",
                    arrayOf(id, vectorBlob),
                ),
            )
            embeddingDao.insertEmbeddingMetadata(EmbeddingEntity(id, contentHash))
        }

        private fun floatArrayToByteArray(floatArray: FloatArray): ByteArray {
            val buffer = ByteBuffer.allocate(floatArray.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (f in floatArray) buffer.putFloat(f)
            return buffer.array()
        }
    }
