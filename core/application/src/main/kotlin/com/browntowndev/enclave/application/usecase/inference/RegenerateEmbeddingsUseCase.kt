package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationStorePort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.util.ArtifactBlockUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest
import javax.inject.Inject

/**
 * (Re-)embeds messages, memories, and document blocks whose content
 * hash changed (ENC-522). Storage/vector writes live behind
 * [EmbeddingRegenerationStorePort]; progress is reported through
 * [onProgress] so driving workers own WorkManager progress mapping.
 */
class RegenerateEmbeddingsUseCase
    @Inject
    constructor(
        private val storePort: EmbeddingRegenerationStorePort,
        private val messageRepository: MessagePort,
        private val memoriesRepository: MemoriesPort,
        private val embeddingEngine: EmbeddingEnginePort,
    ) {
        suspend operator fun invoke(
            fullScanPending: Boolean,
            messageIds: List<String>,
            memoryIds: List<String>,
            documentIds: List<String>,
            onProgress: suspend (
                current: Int,
                total: Int,
                fraction: Float,
            ) -> Unit = { _, _, _ -> },
            onDocumentParseFailed: (documentId: String, error: Throwable) -> Unit = { _, _ -> },
        ) {
            val tasks = mutableListOf<suspend () -> Unit>()
            if (fullScanPending) {
                storePort.allMessageIds().forEach { id -> tasks.add { processMessage(id) } }
                storePort.allMemoryIds().forEach { id -> tasks.add { processMemory(id) } }
                storePort.allDocumentIds().forEach { id -> tasks.add { processDocument(id, onDocumentParseFailed) } }
            } else {
                messageIds.forEach { id -> tasks.add { processMessage(id) } }
                memoryIds.forEach { id -> tasks.add { processMemory(id) } }
                documentIds.forEach { id -> tasks.add { processDocument(id, onDocumentParseFailed) } }
            }

            val actualTotal = tasks.size
            if (actualTotal == 0) {
                onProgress(0, 0, 0f)
                return
            }
            onProgress(0, actualTotal, 0f)

            var actualProcessed = 0
            val maxConcurrency = embeddingEngine.maxConcurrentEmbeddings
            if (maxConcurrency > 1) {
                val semaphore = Semaphore(maxConcurrency)
                val mutex = Mutex()
                coroutineScope {
                    tasks
                        .map { task ->
                            async {
                                semaphore.withPermit {
                                    try {
                                        task()
                                    } catch (c: CancellationException) {
                                        throw c
                                    } catch (ignored: Exception) {
                                        // Per-item failures are isolated between tasks.
                                    } finally {
                                        mutex.withLock {
                                            actualProcessed++
                                            onProgress(actualProcessed, actualTotal, actualProcessed.toFloat() / actualTotal)
                                        }
                                    }
                                }
                            }
                        }.awaitAll()
                }
            } else {
                tasks.forEach { task ->
                    try {
                        task()
                    } finally {
                        actualProcessed++
                        onProgress(actualProcessed, actualTotal, actualProcessed.toFloat() / actualTotal)
                    }
                }
            }
        }

        private suspend fun processMessage(id: String) {
            val message = messageRepository.getMessageById(MessageId(id)) ?: return
            val content = message.content.text
            val hash = content.sha256()
            if (storePort.embeddingHash(id) != hash) {
                val embedding = embeddingEngine.getEmbedding(content)
                storePort.recordMessageEmbedding(message.id, embedding, hash)
            }
        }

        private suspend fun processMemory(id: String) {
            val memory = memoriesRepository.getMemoryById(id) ?: return
            val content = memory.content
            val hash = content.sha256()
            if (storePort.embeddingHash(id) != hash) {
                val embedding = embeddingEngine.getEmbedding(content)
                storePort.recordMemoryEmbedding(id, embedding, hash)
            }
        }

        private suspend fun processDocument(
            id: String,
            onDocumentParseFailed: (documentId: String, error: Throwable) -> Unit,
        ) {
            val doc: JsonObject =
                try {
                    val jsonText = storePort.documentJson(id) ?: return
                    json.parseToJsonElement(jsonText) as JsonObject
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onDocumentParseFailed(id, e)
                    return
                }
            val blocks = doc["blocks"] as? JsonArray ?: return
            blocks.forEachIndexed { index, blockElement ->
                val blockText = ArtifactBlockUtil.getVisibleText(blockElement)
                if (blockText.isBlank()) return@forEachIndexed
                val compositeId = "${id}_$index"
                val hash = blockText.sha256()
                if (storePort.embeddingHash(compositeId) != hash) {
                    try {
                        val embedding = embeddingEngine.getEmbedding(blockText)
                        storePort.recordDocumentBlockEmbedding(compositeId, embedding, hash)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (ignored: Exception) {
                        // Per-block failures are isolated between blocks.
                    }
                }
            }
        }

        private fun String.sha256(): String =
            MessageDigest
                .getInstance("SHA-256")
                .digest(toByteArray())
                .joinToString("") { "%02x".format(it) }

        private companion object {
            // ENC-782: singleton Json (identical config to the former
            // per-invocation allocation in processDocument).
            private val json = Json { ignoreUnknownKeys = true }
        }
    }
