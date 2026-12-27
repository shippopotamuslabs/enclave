package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.sqlite.db.SimpleSQLiteQuery
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationStorePort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.core.infrastructure.data.local.ArtifactBlockEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.security.PersistenceBoundary
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldRef
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.util.ArtifactBlockUtil
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

/** [EmbeddingRegenerationStorePort] adapter over Room DAOs (ENC-522, migrated ENC-1084). */
@Singleton
class EmbeddingRegenerationStoreAdapter
    // Hilt DI constructor: each parameter is a distinct DAO/port dependency.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val messageDao: MessageDao,
        private val memoriesDao: MemoriesDao,
        private val libraryItemDao: LibraryItemDao,
        private val artifactBlockEmbeddingDao: ArtifactBlockEmbeddingDao,
        private val embeddingDao: EmbeddingDao,
        private val messageRepository: MessagePort,
        private val healer: SensitivePersistenceSelfHealer,
    ) : EmbeddingRegenerationStorePort {
        private companion object {
            val json = Json { ignoreUnknownKeys = true }
        }

        override suspend fun allMessageIds(): List<String> = messageDao.getAllIds().map { it.value }

        override suspend fun allMemoryIds(): List<String> = memoriesDao.getAllIds()

        override suspend fun allDocumentIds(): List<String> = libraryItemDao.getAllActiveDocgenIds()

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

        override suspend fun documentBlockTexts(id: String): List<String>? {
            val entity = libraryItemDao.getItemById(id) ?: return null
            val rawJson = entity.documentJson ?: return null
            val jsonText =
                healer.decryptForReadWithLegacyFallback(
                    ref = SensitiveFieldRef("LibraryItemEntity", "documentJson", PersistenceBoundary.ROOM),
                    legacyRefs = listOf(SensitiveFieldRef("DocumentEntity", "json", PersistenceBoundary.ROOM)),
                    entityId = id,
                    value = rawJson,
                ) ?: return null
            val doc = json.parseToJsonElement(jsonText) as JsonObject
            val blocks = doc["blocks"] as? JsonArray ?: return emptyList()
            return blocks.map { block -> ArtifactBlockUtil.getVisibleText(block) }
        }

        override suspend fun recordDocumentBlockEmbedding(
            compositeId: String,
            embedding: FloatArray,
            contentHash: String,
        ) {
            val vectorBlob = floatArrayToByteArray(embedding)
            artifactBlockEmbeddingDao.deleteBlockEmbedding(
                SimpleSQLiteQuery(
                    "DELETE FROM artifact_block_embeddings WHERE id = ?",
                    arrayOf(compositeId),
                ),
            )
            artifactBlockEmbeddingDao.insertBlockEmbedding(
                SimpleSQLiteQuery(
                    "INSERT INTO artifact_block_embeddings(id, vector) VALUES (?, ?)",
                    arrayOf(compositeId, vectorBlob),
                ),
            )
            embeddingDao.insertEmbeddingMetadata(EmbeddingEntity(compositeId, contentHash))
        }

        private fun floatArrayToByteArray(floatArray: FloatArray): ByteArray {
            val buffer = ByteBuffer.allocate(floatArray.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (f in floatArray) buffer.putFloat(f)
            return buffer.array()
        }
    }
