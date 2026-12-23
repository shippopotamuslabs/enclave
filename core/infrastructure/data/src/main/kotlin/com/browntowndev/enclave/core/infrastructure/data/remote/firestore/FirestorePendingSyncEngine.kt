package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

internal class FirestorePendingSyncEngine(
    private val ctx: FirestoreSyncContext,
    private val adapters: List<EntitySyncAdapter<*>>,
    private val syncStateStore: FirestoreSyncStateStore = FirestoreSyncStateStore(),
) {
    private suspend fun syncMetadata(): Map<String, Any?> =
        mapOf(
            "_sync_device_id" to syncStateStore.deviceId(),
            "_sync_client_mutation_id" to syncStateStore.newClientMutationId(),
            "_sync_written_at" to syncStateStore.currentTimeMillis(),
        )

    private suspend fun assertSyncOwnerMatches(userId: String) {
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

    suspend fun syncAllLocalDataToCloud(userId: String): Result<Unit> =
        suspendRunCatching {
            assertSyncOwnerMatches(userId)
            adapters.forEach { it.claimPending() }
            syncPendingChangesInternal(userId).getOrThrow()
        }

    suspend fun syncPendingChanges(userId: String): Result<Unit> = syncPendingChangesInternal(userId)

    suspend fun syncEntitiesToCloud(
        userId: String,
        chats: List<Chat>,
        messages: List<Message>,
    ): Result<Unit> =
        suspendRunCatching {
            assertSyncOwnerMatches(userId)
            val metadata = syncMetadata()
            val allEntities = mutableListOf<Pair<String, Map<String, Any?>>>()
            allEntities.addAll(chats.mapNotNull { chat -> chatEntity(userId = userId, chat = chat, metadata = metadata) })
            allEntities.addAll(messages.mapNotNull { msg -> messageEntity(userId = userId, msg = msg, metadata = metadata) })
            writeEntityBatches(userId, allEntities)
        }.fold(
            onSuccess = { Result.success(Unit) },
            onFailure = { failure ->
                ctx.loggingPort.error(FirestoreSyncContext.TAG, "syncEntitiesToCloud failed", failure)
                Result.failure(failure)
            },
        )

    private fun chatEntity(
        userId: String,
        chat: Chat,
        metadata: Map<String, Any?>,
    ): Pair<String, Map<String, Any?>>? {
        if (chat.id.value.isBlank()) {
            ctx.loggingPort.error(
                FirestoreSyncContext.TAG,
                "Empty chat ID in syncEntitiesToCloud. Skipping.",
            )
            return null
        }
        val data =
            mutableMapOf<String, Any?>(
                "name" to
                    ctx.localEncryption.encryptString(
                        chat.name,
                        AadContext("ChatEntity", "name", chat.id.value).toBytes(),
                    ),
                "created_at" to chat.created.time,
                "last_modified" to chat.lastModified.time,
                "pinned" to chat.pinned,
                "updated_at" to System.currentTimeMillis(),
            ).apply { putAll(metadata) }
        return "users/$userId/chats/${chat.id.value}" to data
    }

    private fun messageEntity(
        userId: String,
        msg: Message,
        metadata: Map<String, Any?>,
    ): Pair<String, Map<String, Any?>>? {
        if (msg.id.value.isBlank()) {
            ctx.loggingPort.error(
                FirestoreSyncContext.TAG,
                "Empty message ID in syncEntitiesToCloud. Skipping.",
            )
            return null
        }
        val msgChatId = msg.chatId
        if (msgChatId == null) {
            ctx.loggingPort.error(
                FirestoreSyncContext.TAG,
                "Null chat ID for message ${msg.id.value} in syncEntitiesToCloud. Skipping.",
            )
            return null
        }
        val data =
            mutableMapOf<String, Any?>(
                "chat_id" to msgChatId.value,
                "content" to
                    ctx.localEncryption.encryptString(
                        msg.content.text,
                        AadContext("MessageEntity", "content", msg.id.value).toBytes(),
                    ),
                "role" to msg.role.name,
                "message_state" to msg.messageState.name,
                "created_at" to msg.createdAt,
                "model_type" to msg.modelType?.name,
                "updated_at" to System.currentTimeMillis(),
            ).apply { putAll(metadata) }
        return "users/$userId/messages/${msg.id.value}" to data
    }

    private suspend fun writeEntityBatches(
        userId: String,
        allEntities: List<Pair<String, Map<String, Any?>>>,
    ) {
        if (allEntities.isEmpty()) return
        allEntities.chunked(500).forEach { batchItems ->
            if (ctx.userIdProvider() != userId) {
                throw IllegalStateException("Signed-in user changed during syncEntitiesToCloud")
            }
            ctx.firestore
                .runBatch { batch ->
                    batchItems.forEach { (path, data) ->
                        batch.set(ctx.firestore.document(path), data, SetOptions.merge())
                    }
                }.await()
        }
    }

    private suspend fun syncPendingChangesInternal(userId: String): Result<Unit> =
        suspendRunCatching {
            assertSyncOwnerMatches(userId)
            for (adapter in adapters) {
                syncAdapterPendingChanges(adapter, userId)
            }
        }.fold(
            onSuccess = { Result.success(Unit) },
            onFailure = { failure ->
                ctx.loggingPort.error(FirestoreSyncContext.TAG, "syncPendingChanges failed", failure)
                Result.failure(failure)
            },
        )

    private suspend fun <T> syncAdapterPendingChanges(
        adapter: EntitySyncAdapter<T>,
        userId: String,
    ) {
        adapter.claimPending()
        val pending = adapter.getClaimedForSync()
        if (pending.isEmpty()) return

        ctx.loggingPort.debug(
            FirestoreSyncContext.TAG,
            "Syncing ${pending.size} pending changes for ${adapter.collectionPath}",
        )
        pending.chunked(500).forEach { batchItems ->
            val metadata = syncMetadata()
            val upserts =
                batchItems
                    .filter { !adapter.shouldDelete(it) }
                    .map { entity -> buildUpsert(adapter = adapter, entity = entity, metadata = metadata) }
            val deletes = batchItems.filter { adapter.shouldDelete(it) }
            val writableUpserts =
                upserts.filter { (entity, data) ->
                    data.isNotEmpty() && adapter.getEntityId(entity).isNotBlank()
                }
            val writableDeletes =
                deletes.filter { entity ->
                    adapter.getEntityId(entity).isNotBlank()
                }

            if (ctx.userIdProvider() != userId) {
                throw IllegalStateException("Signed-in user changed during syncAdapterPendingChanges")
            }
            writePendingBatch(userId = userId, adapter = adapter, upserts = upserts, deletes = deletes)
            val syncedEntities = writableUpserts.map { it.first } + writableDeletes
            if (syncedEntities.isNotEmpty()) {
                adapter.markSynced(syncedEntities)
            }
        }
    }

    private suspend fun <T> buildUpsert(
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
                    .repairOutbound(
                        collectionPath = adapter.collectionPath,
                        entityId = adapter.getEntityId(repairedEntity),
                        data = rawData,
                    ).toMutableMap()
                    .apply { putAll(metadata) }
            }
        return repairedEntity to data
    }

    private suspend fun <T> writePendingBatch(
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

    private fun <T> entityPathOrNull(
        userId: String,
        adapter: EntitySyncAdapter<T>,
        entity: T,
    ): String? {
        val entityId = adapter.getEntityId(entity)
        if (entityId.isBlank()) {
            ctx.loggingPort.error(
                FirestoreSyncContext.TAG,
                "Empty entity ID for ${adapter.collectionPath} in syncAdapterPendingChanges. Skipping.",
            )
            return null
        }
        return "users/$userId/${adapter.collectionPath}/$entityId"
    }
}
