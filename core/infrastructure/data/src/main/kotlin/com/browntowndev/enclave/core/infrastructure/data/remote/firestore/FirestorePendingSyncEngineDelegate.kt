package com.browntowndev.enclave.core.infrastructure.data.remote.firestore
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveBoundaryException
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

internal const val OPERATION_PENDING_SYNC_UPLOAD: String = "cloud.sync.pending_upload"

internal class FirestorePendingSyncEngineDelegate(
    private val ctx: FirestoreSyncContext,
    private val adapters: List<EntitySyncAdapter<*>>,
    private val syncStateStore: FirestoreSyncStateStore,
) {
    suspend fun syncMetadata(): Map<String, Any?> =
        mapOf(
            "_sync_device_id" to syncStateStore.deviceId(),
            "_sync_client_mutation_id" to syncStateStore.newClientMutationId(),
            "_sync_written_at" to syncStateStore.currentTimeMillis(),
        )

    suspend fun assertSyncOwnerMatches(userId: String) {
        if (ctx.userIdProvider() != userId) {
            throw IllegalStateException("Signed-in user changed before sync")
        }
        val activeOwner = syncStateStore.activeOwnerUid()
        if (activeOwner != null && activeOwner != userId) {
            throw IllegalStateException("Pending sync owner mismatch: local sync state belongs to another account")
        }
        if (activeOwner == null) {
            syncStateStore.setActiveOwnerUid(userId)
        }
    }

    /** Raw (collectionPath, entityId, plaintext data) for a chat; encryption stays with the caller. */
    fun chatRawEntity(chat: Chat): Triple<String, String, Map<String, Any?>>? {
        if (chat.id.value.isBlank()) {
            DebugLog.e(
                FirestoreSyncContext.TAG,
                "Empty chat ID in syncEntitiesToCloud. Skipping.",
            )
            return null
        }
        val data =
            mutableMapOf<String, Any?>(
                "name" to chat.name,
                "created_at" to chat.created.time,
                "last_modified" to chat.lastModified.time,
                "pinned" to chat.pinned,
                "updated_at" to System.currentTimeMillis(),
            )
        return Triple("chats", chat.id.value, data)
    }

    /** Raw (collectionPath, entityId, plaintext data) for a message; encryption stays with the caller. */
    fun messageRawEntity(msg: Message): Triple<String, String, Map<String, Any?>>? {
        if (msg.id.value.isBlank()) {
            DebugLog.e(
                FirestoreSyncContext.TAG,
                "Empty message ID in syncEntitiesToCloud. Skipping.",
            )
            return null
        }
        val msgChatId = msg.chatId
        if (msgChatId == null) {
            DebugLog.e(
                FirestoreSyncContext.TAG,
                "Null chat ID for message ${msg.id.value} in syncEntitiesToCloud. Skipping.",
            )
            return null
        }
        val data =
            mutableMapOf<String, Any?>(
                "chat_id" to msgChatId.value,
                "content" to msg.content.text,
                "role" to msg.role.name,
                // apiValue spelling, same as MessageSyncHandler (slice G chomp):
                // one wire encoding for message_state in both writers.
                "message_state" to msg.messageState.apiValue,
                "failure_kind" to msg.failureKind,
                "failure_correlation_id" to msg.failureCorrelationId,
                "created_at" to msg.createdAt,
                "model_type" to msg.modelType?.name,
                "updated_at" to System.currentTimeMillis(),
            )
        return Triple("messages", msg.id.value, data)
    }

    suspend fun encryptEntity(
        collectionPath: String,
        entityId: String,
        data: Map<String, Any?>,
        metadata: Map<String, Any?>,
    ): Map<String, Any?> =
        ctx.firestoreSensitiveFieldRepairer
            .encryptOutbound(collectionPath = collectionPath, entityId = entityId, data = data)
            .toMutableMap()
            .apply { putAll(metadata) }

    suspend fun writeEntityBatches(
        userId: String,
        allEntities: List<Pair<String, Map<String, Any?>>>,
    ) {
        if (allEntities.isEmpty()) return
        allEntities.chunked(500).forEach { batchItems ->
            verifyPendingBatchOwner(ctx, userId, "syncEntitiesToCloud")
            ctx.firestore
                .runBatch { batch ->
                    batchItems.forEach { (path, data) ->
                        batch.set(ctx.firestore.document(path), data, SetOptions.merge())
                    }
                }.await()
        }
    }

    suspend fun syncPendingChangesInternal(userId: String): Result<Unit> =
        suspendRunCatching {
            assertSyncOwnerMatches(userId)
            for (adapter in adapters) {
                syncAdapterPendingChanges(adapter, userId)
            }
        }.fold(
            onSuccess = { Result.success(Unit) },
            onFailure = { failure ->
                DebugLog.e(FirestoreSyncContext.TAG, "syncPendingChanges failed", failure)
                Result.failure(failure)
            },
        )

    suspend fun <T> syncAdapterPendingChanges(
        adapter: EntitySyncAdapter<T>,
        userId: String,
    ) {
        adapter.claimPending()
        val pending = adapter.getClaimedForSync()
        if (pending.isEmpty()) return

        DebugLog.d(
            FirestoreSyncContext.TAG,
            "Syncing ${pending.size} pending changes for ${adapter.collectionPath}",
        )
        pending.chunked(500).forEach { batchItems ->
            // Verify before any encrypt work for this chunk; re-verified before write below.
            verifyPendingBatchOwner(ctx, userId, adapter.collectionPath)
            val metadata = syncMetadata()
            val upserts = mutableListOf<Pair<T, Map<String, Any?>>>()
            batchItems
                .filter { !adapter.shouldDelete(it) }
                .forEach { entity ->
                    try {
                        upserts += buildUpsert(adapter = adapter, entity = entity, metadata = metadata)
                    } catch (e: SensitiveBoundaryException) {
                        // Contained: this entity stays pending; the rest proceed.
                        emitSensitiveBoundaryFailure(ctx, e)
                    }
                }
            val deletes = batchItems.filter { adapter.shouldDelete(it) }
            val writableUpserts =
                upserts.filter { (entity, data) ->
                    data.isNotEmpty() && adapter.getEntityId(entity).isNotBlank()
                }
            val writableDeletes =
                deletes.filter { entity ->
                    adapter.getEntityId(entity).isNotBlank()
                }

            verifyPendingBatchOwner(ctx, userId, adapter.collectionPath)
            writePendingBatch(userId = userId, adapter = adapter, upserts = upserts, deletes = deletes)
            val syncedEntities = writableUpserts.map { it.first } + writableDeletes
            if (syncedEntities.isNotEmpty()) {
                adapter.markSynced(syncedEntities)
            }
        }
    }

    suspend fun <T> buildUpsert(
        adapter: EntitySyncAdapter<T>,
        entity: T,
        metadata: Map<String, Any?>,
    ): Pair<T, Map<String, Any?>> {
        val repairedEntity = adapter.repairForSync(entity)
        val rawData = adapter.toFirestore(repairedEntity)
        val data: Map<String, Any?> =
            if (rawData.isEmpty()) {
                emptyMap()
            } else {
                ctx.firestoreSensitiveFieldRepairer
                    .encryptOutbound(
                        collectionPath = adapter.collectionPath,
                        entityId = adapter.getEntityId(repairedEntity),
                        data = rawData,
                    ).toMutableMap()
                    .apply { putAll(metadata) }
            }
        return repairedEntity to data
    }

    suspend fun <T> writePendingBatch(
        userId: String,
        adapter: EntitySyncAdapter<T>,
        upserts: List<Pair<T, Map<String, Any?>>>,
        deletes: List<T>,
    ) {
        ctx.firestore
            .runBatch { batch ->
                upserts.forEach { (entity, data) ->
                    if (data.isNotEmpty()) {
                        entityPathOrNull(userId = userId, adapter = adapter, entity = entity)?.let { path ->
                            batch.set(ctx.firestore.document(path), data, SetOptions.merge())
                        }
                    }
                }
                deletes.forEach { entity ->
                    entityPathOrNull(userId = userId, adapter = adapter, entity = entity)?.let { path ->
                        batch.delete(ctx.firestore.document(path))
                    }
                }
            }.await()
    }

}

private fun <T> entityPathOrNull(
    userId: String,
    adapter: EntitySyncAdapter<T>,
    entity: T,
): String? {
    val entityId = adapter.getEntityId(entity)
    if (entityId.isBlank()) {
        DebugLog.e(
            FirestoreSyncContext.TAG,
            "Empty entity ID for ${adapter.collectionPath} in syncAdapterPendingChanges. Skipping.",
        )
        return null
    }
    return "users/$userId/${adapter.collectionPath}/$entityId"
}

/** One bounded `cloud.sync.sensitive_hydration` outcome for a contained entity failure. */
internal suspend fun emitSensitiveBoundaryFailure(
    ctx: FirestoreSyncContext,
    failure: SensitiveBoundaryException,
) {
    ctx.emitter.emitExpectedFailure(
        tag = FirestoreSyncContext.TAG,
        operationName = OPERATION_SENSITIVE_HYDRATION,
        errorType = failure.errorType(),
        boundedMessage = failure.boundedMessage(),
    )
}

/**
 * ENC-1387 per-batch owner re-verification: the batch owner ([userId]) must
 * still match both the signed-in uid and the persisted LocalDataOwner uid
 * (when one exists) before the batch uploads. Mismatch aborts fail-closed
 * and records telemetry; nothing in the batch is written.
 */
internal suspend fun verifyPendingBatchOwner(
    ctx: FirestoreSyncContext,
    userId: String,
    collectionPath: String,
) {
    val signedInUid = ctx.userIdProvider()
    val ownerUid = ctx.localDataOwner.ownerUid()
    val ownerMismatch = ownerUid != null && ownerUid != userId
    if (signedInUid != userId || ownerMismatch) {
        ctx.emitter.emitExpectedFailure(
            tag = FirestoreSyncContext.TAG,
            operationName = OPERATION_PENDING_SYNC_UPLOAD,
            errorType = OperationErrorType.AUTH_UNAUTHENTICATED,
            boundedMessage = "pending_sync_owner_mismatch;collection=$collectionPath",
        )
        throw IllegalStateException("Pending sync owner mismatch before upload to $collectionPath")
    }
}
