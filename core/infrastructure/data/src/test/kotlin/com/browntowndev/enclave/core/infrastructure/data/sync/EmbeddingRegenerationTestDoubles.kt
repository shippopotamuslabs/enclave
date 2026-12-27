package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.ProgressUpdater
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import com.browntowndev.enclave.core.infrastructure.data.local.ArtifactBlockEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MemoryEmbeddingMatch
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.util.UUID
import java.util.concurrent.Executor

/**
 * In-memory [EmbeddingDao] fake (ENC-28). The vec0 virtual-table raw queries cannot
 * run without the sqlite-vec native extension, so they are recorded as no-ops;
 * embedding metadata (a plain Room table in production) is kept in a real map.
 */
class FakeEmbeddingDao : EmbeddingDao {
    val metadata = mutableMapOf<String, EmbeddingEntity>()

    /** Raw-query SQL strings passed to [insertEmbedding], in call order. */
    val rawInserts = mutableListOf<String>()

    var replaceEmbeddingCallCount = 0
        private set

    override suspend fun searchSimilarMessages(query: SupportSQLiteQuery): List<String> = emptyList()

    override suspend fun searchMemoryEmbeddingMatches(query: SupportSQLiteQuery): List<MemoryEmbeddingMatch> = emptyList()

    override suspend fun insertEmbedding(query: SupportSQLiteQuery): Long {
        rawInserts += query.sql
        return 1L
    }

    override suspend fun replaceEmbedding(
        deleteQuery: SupportSQLiteQuery,
        insertQuery: SupportSQLiteQuery,
    ) {
        replaceEmbeddingCallCount++
        insertEmbedding(deleteQuery)
        insertEmbedding(insertQuery)
    }

    override suspend fun getEmbeddingMetadata(messageId: String): EmbeddingEntity? = metadata[messageId]

    override suspend fun insertEmbeddingMetadata(entity: EmbeddingEntity) {
        metadata[entity.messageId] = entity
    }

    override suspend fun deleteEmbeddingMetadata(messageId: String) {
        metadata.remove(messageId)
    }
}

/** In-memory [LibraryItemDao] fake (ENC-28, migrated ENC-1084), backed by an item map. */
class FakeLibraryItemDao : LibraryItemDao {
    val items = mutableMapOf<String, LibraryItemEntity>()

    override fun observeItems(segment: String?): Flow<List<LibraryItemEntity>> =
        flowOf(
            items.values
                .filter { !it.deleted && (segment == null || it.segment == segment) }
                .sortedByDescending { it.createdAt },
        )

    override fun observeItemsInFolder(
        segment: String,
        folderId: String?,
    ): Flow<List<LibraryItemEntity>> =
        flowOf(items.values.filter { it.segment == segment && it.folderId == folderId && !it.deleted })

    override fun observeDocgenItemsByChatId(chatId: ChatId): Flow<List<LibraryItemEntity>> = flowOf(emptyList())

    override fun observeDocgenItemsByMessageId(messageId: MessageId): Flow<List<LibraryItemEntity>> =
        flowOf(items.values.filter { it.messageId == messageId && it.sourceKind == "DOCGEN" && !it.deleted })

    override suspend fun getItemById(id: String): LibraryItemEntity? = items[id]?.takeIf { !it.deleted }

    override suspend fun findBySessionAndContentHash(
        sessionId: String,
        contentHash: String,
    ): LibraryItemEntity? =
        items.values.firstOrNull { it.sessionId == sessionId && it.contentHash == contentHash && !it.deleted }

    override suspend fun insertItem(item: LibraryItemEntity) {
        items[item.id] = item
    }

    override suspend fun updateItem(item: LibraryItemEntity) {
        items[item.id] = item
    }

    override suspend fun getAllActiveIdsBySegment(segment: String): List<String> =
        items.values.filter { it.segment == segment && !it.deleted }.map { it.id }

    override suspend fun getAllActiveDocgenIds(): List<String> =
        items.values.filter { it.sourceKind == "DOCGEN" && !it.deleted }.map { it.id }
}

/** In-memory [ArtifactBlockEmbeddingDao] fake (ENC-1084). */
class FakeArtifactBlockEmbeddingDao : ArtifactBlockEmbeddingDao {
    /** Raw-query SQL strings passed to the block-embedding writers, in call order. */
    val blockEmbeddingWrites = mutableListOf<String>()

    override suspend fun deleteBlockEmbedding(query: SupportSQLiteQuery): Int {
        blockEmbeddingWrites += query.sql
        return 1
    }

    override suspend fun insertBlockEmbedding(query: SupportSQLiteQuery): Long {
        blockEmbeddingWrites += query.sql
        return 1L
    }

    override suspend fun searchSimilarBlocks(query: SupportSQLiteQuery): List<String> = emptyList()
}

/**
 * [com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort] fake (ENC-28)
 * with a scripted concurrency cap that tracks how many [getEmbedding] calls are
 * simultaneously in flight (each call holds for 50ms of caller-context time).
 */
class ConcurrencyTrackingEmbeddingEngine(
    override val maxConcurrentEmbeddings: Int,
) : com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort {
    private val lock = Any()
    private var activeCalls = 0

    var maxConcurrentActiveCalls = 0
        private set

    override suspend fun getEmbedding(text: String): FloatArray {
        synchronized(lock) {
            activeCalls++
            maxConcurrentActiveCalls = maxOf(maxConcurrentActiveCalls, activeCalls)
        }
        kotlinx.coroutines.delay(50)
        synchronized(lock) {
            activeCalls--
        }
        return floatArrayOf()
    }

    override suspend fun close() = Unit
}

/** [ProgressUpdater] fake (ENC-28) that records every progress payload. */
class RecordingProgressUpdater : ProgressUpdater {
    val updates = mutableListOf<Data>()

    @Suppress("UNCHECKED_CAST")
    override fun updateProgress(
        context: Context,
        id: UUID,
        data: Data,
    ): ListenableFuture<Void> {
        updates += data
        return Futures.immediateFuture(null) as ListenableFuture<Void>
    }
}

/** [ForegroundUpdater] fake (ENC-28) that records every foreground promotion payload. */
class RecordingForegroundUpdater : ForegroundUpdater {
    val updates = mutableListOf<androidx.work.ForegroundInfo>()

    @Suppress("UNCHECKED_CAST")
    override fun setForegroundAsync(
        context: Context,
        id: UUID,
        foregroundInfo: androidx.work.ForegroundInfo,
    ): ListenableFuture<Void> {
        updates += foregroundInfo
        return Futures.immediateFuture(null) as ListenableFuture<Void>
    }
}

/**
 * Builds real [WorkerParameters] (ENC-28) wired to the given [ProgressUpdater],
 * replacing MockK-relaxed parameters in worker tests. CoroutineWorker.setProgress
 * routes through [progressUpdater], so progress writes stay observable.
 */
fun realWorkerParameters(
    progressUpdater: ProgressUpdater = RecordingProgressUpdater(),
    inputData: Data = Data.EMPTY,
    runAttemptCount: Int = 0,
    foregroundUpdater: ForegroundUpdater = RecordingForegroundUpdater(),
): WorkerParameters =
    WorkerParameters(
        UUID.randomUUID(),
        inputData,
        emptyList(),
        WorkerParameters.RuntimeExtras(),
        runAttemptCount,
        0,
        Executor { it.run() },
        Dispatchers.Unconfined,
        WorkManagerTaskExecutor(Executor { it.run() }),
        // work-runtime 2.11 removed WorkerFactory.getDefaultWorkerFactory();
        // an inert factory that creates nothing is the equivalent filler here.
        object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker? = null
        },
        progressUpdater,
        foregroundUpdater,
    )
