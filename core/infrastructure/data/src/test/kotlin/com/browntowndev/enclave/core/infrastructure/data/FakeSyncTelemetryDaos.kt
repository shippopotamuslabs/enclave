package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.FirestoreSyncPlaceholderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity

class FakeFirestoreSyncPlaceholderDao : FirestoreSyncPlaceholderDao() {
    override suspend fun insertChatIfAbsent(chatEntity: ChatEntity): Long = 1L

    override suspend fun insertMessageIfAbsent(messageEntity: MessageEntity): Long = 1L
}

class FakeTelemetryEventDao : TelemetryEventDao() {
    val insertedEvents = mutableListOf<TelemetryEventEntity>()
    val markUploadedCalls = mutableListOf<List<String>>()
    val deleteByIdsCalls = mutableListOf<List<String>>()
    val evictOldestCalls = mutableListOf<Int>()
    var deleteUploadedCallCount = 0
    var countResult: Int? = null
    var insertFailure: Throwable? = null
    val pendingUploadsQueue = ArrayDeque<List<TelemetryEventEntity>>()
    var pendingUploadsResult: List<TelemetryEventEntity> = emptyList()

    override suspend fun insert(event: TelemetryEventEntity) {
        insertFailure?.let { throw it }
        insertedEvents += event
    }

    override suspend fun getPendingUploads(limit: Int): List<TelemetryEventEntity> =
        if (pendingUploadsQueue.isNotEmpty()) pendingUploadsQueue.removeFirst() else pendingUploadsResult

    override suspend fun markUploaded(ids: List<String>) {
        markUploadedCalls += ids
    }

    override suspend fun evictOldest(count: Int) {
        evictOldestCalls += count
    }

    override suspend fun getCount(): Int = countResult ?: insertedEvents.size

    override suspend fun deleteUploaded() {
        deleteUploadedCallCount++
    }

    override suspend fun deleteByIds(ids: List<String>) {
        deleteByIdsCalls += ids
    }
}
