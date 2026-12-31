package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptKindEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisEntity
import com.browntowndev.enclave.core.infrastructure.data.local.SteerSegmentDao
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeMessageInferenceTelemetryDao : MessageInferenceTelemetryDao() {
    var claimedForSyncResult: List<MessageInferenceTelemetryEntity> = emptyList()
    val markSyncedCalls = mutableListOf<List<String>>()

    val rowsById = LinkedHashMap<String, MessageInferenceTelemetryEntity>()
    private val rowsFlow = MutableStateFlow<List<MessageInferenceTelemetryEntity>>(emptyList())

    private fun publish() {
        rowsFlow.value = rowsById.values.toList()
    }

    private fun put(row: MessageInferenceTelemetryEntity) {
        rowsById[row.id] = row
        publish()
    }

    override suspend fun insertAll(rows: List<MessageInferenceTelemetryEntity>) {
        rows.forEach(::put)
    }

    override suspend fun upsert(entity: MessageInferenceTelemetryEntity) = put(entity)

    override suspend fun getById(id: String): MessageInferenceTelemetryEntity? = rowsById[id]

    override fun observeByMessageId(messageId: String): Flow<List<MessageInferenceTelemetryEntity>> =
        rowsFlow.map { rows ->
            rows
                .filter { it.messageId == messageId && !it.deleted }
                .sortedBy { it.sequenceIndex }
        }

    override fun observeByChatId(chatId: String): Flow<List<MessageInferenceTelemetryEntity>> =
        rowsFlow.map { rows -> rows.filter { it.chatId == chatId && !it.deleted } }

    override fun observeAll(): Flow<List<MessageInferenceTelemetryEntity>> = rowsFlow.map { rows -> rows.filter { !it.deleted } }

    override suspend fun claimPending() {
        rowsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MessageInferenceTelemetryEntity> =
        if (rowsById.isEmpty()) {
            claimedForSyncResult
        } else {
            rowsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        markSyncedCalls += ids
        ids.forEach { id ->
            rowsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        rowsById[id]?.let { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun softDeleteAllActiveForMessage(
        messageId: String,
        timestamp: Long,
    ) {
        rowsById.values
            .filter { it.messageId == messageId && !it.deleted }
            .forEach { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }
}

class FakeSteerSegmentDao(
    private val segments: FakeMessageTranscriptSegmentDao,
) : SteerSegmentDao {
    override suspend fun activeSteers(): List<MessageTranscriptSegmentEntity> =
        segments.segmentsById.values.filter { segment ->
            !segment.deleted && segment.kind == MessageTranscriptKindEntity.USER_STEER
        }
}

class FakeMessageTranscriptSegmentDao : MessageTranscriptSegmentDao() {
    var claimedForSyncResult: List<MessageTranscriptSegmentEntity> = emptyList()
    val markSyncedCalls = mutableListOf<List<String>>()

    /** Message-to-chat linkage for the `observeSegmentsForChat` join. */
    val chatIdsByMessageId = mutableMapOf<MessageId, ChatId>()

    val segmentsById = LinkedHashMap<String, MessageTranscriptSegmentEntity>()
    private val segmentsFlow = MutableStateFlow<List<MessageTranscriptSegmentEntity>>(emptyList())

    private fun publish() {
        segmentsFlow.value = segmentsById.values.toList()
    }

    private fun put(segment: MessageTranscriptSegmentEntity) {
        segmentsById[segment.id] = segment
        publish()
    }

    override fun observeSegmentsForChat(chatId: ChatId): Flow<List<MessageTranscriptSegmentEntity>> =
        segmentsFlow.map { segments ->
            segments
                .filter {
                    !it.deleted &&
                        (it.kind != MessageTranscriptKindEntity.USER_STEER || it.ordinal >= 0) &&
                        chatIdsByMessageId[it.messageId] == chatId
                }
                .sortedWith(compareBy<MessageTranscriptSegmentEntity> { it.messageId.value }.thenBy { it.ordinal })
        }

    override suspend fun getById(id: String): MessageTranscriptSegmentEntity? = segmentsById[id]

    override suspend fun softDeleteAllActiveForMessage(
        messageId: MessageId,
        timestamp: Long,
    ) {
        segmentsById.values
            .filter {
                it.messageId == messageId &&
                    !it.deleted &&
                    it.kind != MessageTranscriptKindEntity.USER_STEER
            }
            .forEach { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun insertAll(segments: List<MessageTranscriptSegmentEntity>) {
        segments.forEach(::put)
    }

    override suspend fun upsert(entity: MessageTranscriptSegmentEntity) = put(entity)

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        segmentsById[id]?.let { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun claimPending() {
        segmentsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MessageTranscriptSegmentEntity> =
        if (segmentsById.isEmpty()) {
            claimedForSyncResult
        } else {
            segmentsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        markSyncedCalls += ids
        ids.forEach { id ->
            segmentsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeMessageFileDao : MessageFileDao {
    var claimedForSyncResult: List<MessageFileEntity> = emptyList()

    /** Message-to-chat linkage for the `softDeleteByChatId` subquery. */
    val chatIdsByMessageId = mutableMapOf<MessageId, ChatId>()

    val filesById = LinkedHashMap<String, MessageFileEntity>()

    private fun put(file: MessageFileEntity) {
        filesById[file.id] = file
    }

    override suspend fun insert(entity: MessageFileEntity) = put(entity)

    override suspend fun getById(id: String): MessageFileEntity? = filesById[id]?.takeUnless { it.deleted }

    override suspend fun getByIdIncludingDeleted(id: String): MessageFileEntity? = filesById[id]

    override suspend fun getByMessageId(messageId: MessageId): List<MessageFileEntity> =
        filesById.values.filter { it.messageId == messageId.value && !it.deleted }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        filesById[id]?.let {
            put(
                it.copy(deleted = true, syncStatus = "PENDING_UPLOAD", updatedAt = timestamp),
            )
        }
    }

    override suspend fun getPendingUploads(): List<MessageFileEntity> =
        filesById.values.filter { it.syncStatus == "PENDING_UPLOAD" && !it.deleted }

    override suspend fun getPendingDeletions(): List<MessageFileEntity> =
        filesById.values.filter { it.deleted && it.syncStatus != "DELETED" }

    override suspend fun markCloudDeleted(
        id: String,
        timestamp: Long,
    ) {
        filesById[id]?.let { put(it.copy(syncStatus = "DELETED", updatedAt = timestamp)) }
    }

    override suspend fun updateStatus(
        id: String,
        status: String,
        timestamp: Long,
    ) {
        filesById[id]?.let { put(it.copy(syncStatus = status, updatedAt = timestamp)) }
    }

    override suspend fun updateStagingUrl(
        id: String,
        url: String?,
    ) {
        filesById[id]?.let { put(it.copy(stagingRemoteUrl = url)) }
    }

    override suspend fun markUploaded(
        id: String,
        remoteUrl: String,
        timestamp: Long,
    ) {
        filesById[id]?.let {
            put(
                it.copy(
                    syncStatus = "UPLOADED",
                    remoteUrl = remoteUrl,
                    stagingRemoteUrl = null,
                    pendingSync = 1,
                    updatedAt = timestamp,
                ),
            )
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (filesById[id]?.deleted == true) filesById.remove(id)
        }
    }

    override suspend fun softDeleteByMessageId(
        messageId: MessageId,
        timestamp: Long,
    ) {
        filesById.values
            .filter { it.messageId == messageId.value && !it.deleted }
            .forEach {
                put(it.copy(deleted = true, syncStatus = "PENDING_UPLOAD", updatedAt = timestamp))
            }
    }

    override suspend fun softDeleteByChatId(
        chatId: ChatId,
        timestamp: Long,
    ) {
        filesById.values
            .filter {
                !it.deleted && chatIdsByMessageId[MessageId(it.messageId)] == chatId
            }.forEach {
                put(it.copy(deleted = true, syncStatus = "PENDING_UPLOAD", updatedAt = timestamp))
            }
    }

    override suspend fun claimPending() {
        filesById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MessageFileEntity> =
        if (filesById.isEmpty()) {
            claimedForSyncResult
        } else {
            filesById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            filesById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeMessageVisionAnalysisDao : MessageVisionAnalysisDao {
    var claimedForSyncResult: List<MessageVisionAnalysisEntity> = emptyList()

    val analysesById = LinkedHashMap<String, MessageVisionAnalysisEntity>()

    private fun put(entity: MessageVisionAnalysisEntity) {
        analysesById[entity.id] = entity
    }

    override suspend fun upsert(entity: MessageVisionAnalysisEntity) = put(entity)

    override suspend fun getById(id: String): MessageVisionAnalysisEntity? = analysesById[id]?.takeUnless { it.deleted }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        analysesById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (analysesById[id]?.deleted == true) analysesById.remove(id)
        }
    }

    override suspend fun getByUserMessageIds(userMessageIds: List<MessageId>): List<MessageVisionAnalysisEntity> =
        analysesById.values
            .filter { !it.deleted && it.userMessageId in userMessageIds }
            .sortedBy { it.createdAt }

    override suspend fun claimPending() {
        analysesById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MessageVisionAnalysisEntity> =
        if (analysesById.isEmpty()) {
            claimedForSyncResult
        } else {
            analysesById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            analysesById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeMessageCommittedInferencePromptDao : MessageCommittedInferencePromptDao {
    val promptsByMessageId = LinkedHashMap<MessageId, MessageCommittedInferencePromptEntity>()

    override suspend fun insertOrUpdate(entity: MessageCommittedInferencePromptEntity) {
        promptsByMessageId[entity.messageId] = entity
    }

    override suspend fun getByMessageId(messageId: MessageId): MessageCommittedInferencePromptEntity? = promptsByMessageId[messageId]

    override suspend fun getByMessageIds(messageIds: List<MessageId>): List<MessageCommittedInferencePromptEntity> =
        messageIds.mapNotNull { promptsByMessageId[it] }

    override suspend fun deleteByMessageId(messageId: MessageId) {
        promptsByMessageId.remove(messageId)
    }
}
