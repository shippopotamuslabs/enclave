package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationStorePort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.util.sha256Hex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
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
        // ENC-943 (LongParameterList, 9 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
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
            val tasks =
                buildTasks(
                    fullScanPending = fullScanPending,
                    messageIds = messageIds,
                    memoryIds = memoryIds,
                    documentIds = documentIds,
                    onDocumentParseFailed = onDocumentParseFailed,
                )

            val actualTotal = tasks.size
            if (actualTotal == 0) {
                onProgress(0, 0, 0f)
                return
            }
            onProgress(0, actualTotal, 0f)

            val maxConcurrency = embeddingEngine.maxConcurrentEmbeddings
            if (maxConcurrency > 1) {
                runConcurrently(
                    tasks = tasks,
                    maxConcurrency = maxConcurrency,
                    total = actualTotal,
                    onProgress = onProgress,
                )
            } else {
                runSequentially(
                    tasks = tasks,
                    total = actualTotal,
                    onProgress = onProgress,
                )
            }
        }

        /** Builds the per-entity embedding tasks from either the full scan or the caller-supplied ids. */
        private suspend fun buildTasks(
            fullScanPending: Boolean,
            messageIds: List<String>,
            memoryIds: List<String>,
            documentIds: List<String>,
            onDocumentParseFailed: (documentId: String, error: Throwable) -> Unit,
        ): List<suspend () -> Unit> {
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
            return tasks
        }

        /** Runs tasks with bounded concurrency; per-item failures are isolated between tasks. */
        private suspend fun runConcurrently(
            tasks: List<suspend () -> Unit>,
            maxConcurrency: Int,
            total: Int,
            onProgress: suspend (current: Int, total: Int, fraction: Float) -> Unit,
        ) {
            var actualProcessed = 0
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
                                        onProgress(actualProcessed, total, actualProcessed.toFloat() / total)
                                    }
                                }
                            }
                        }
                    }.awaitAll()
            }
        }

        /** Runs tasks one at a time, reporting progress after each; failures propagate. */
        private suspend fun runSequentially(
            tasks: List<suspend () -> Unit>,
            total: Int,
            onProgress: suspend (current: Int, total: Int, fraction: Float) -> Unit,
        ) {
            var actualProcessed = 0
            tasks.forEach { task ->
                try {
                    task()
                } finally {
                    actualProcessed++
                    onProgress(actualProcessed, total, actualProcessed.toFloat() / total)
                }
            }
        }

        private suspend fun processMessage(id: String) {
            val message = messageRepository.getMessageById(MessageId(id)) ?: return
            val content = message.content.text
            val hash = content.sha256Hex()
            if (storePort.embeddingHash(id) != hash) {
                val embedding = embeddingEngine.getEmbedding(content)
                storePort.recordMessageEmbedding(message.id, embedding, hash)
            }
        }

        private suspend fun processMemory(id: String) {
            val memory = memoriesRepository.getMemoryById(id) ?: return
            val content = memory.content
            val hash = content.sha256Hex()
            if (storePort.embeddingHash(id) != hash) {
                val embedding = embeddingEngine.getEmbedding(content)
                storePort.recordMemoryEmbedding(id, embedding, hash)
            }
        }

        private suspend fun processDocument(
            id: String,
            onDocumentParseFailed: (documentId: String, error: Throwable) -> Unit,
        ) {
            val blockTexts =
                try {
                    storePort.documentBlockTexts(id) ?: return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onDocumentParseFailed(id, e)
                    return
                }
            blockTexts.forEachIndexed { index, blockText ->
                if (blockText.isBlank()) return@forEachIndexed
                val compositeId = "${id}_$index"
                val hash = blockText.sha256Hex()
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

    }
