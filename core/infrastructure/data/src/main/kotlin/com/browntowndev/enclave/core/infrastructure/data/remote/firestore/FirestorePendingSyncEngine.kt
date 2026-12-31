package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveBoundaryException
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.util.suspendRunCatching

internal class FirestorePendingSyncEngine(
    private val ctx: FirestoreSyncContext,
    private val adapters: List<EntitySyncAdapter<*>>,
    private val syncStateStore: FirestoreSyncStateStore = FirestoreSyncStateStore(),
) {
    private val delegate = FirestorePendingSyncEngineDelegate(ctx = ctx, adapters = adapters, syncStateStore = syncStateStore)

    suspend fun syncAllLocalDataToCloud(userId: String): Result<Unit> =
        suspendRunCatching {
            delegate.assertSyncOwnerMatches(userId)
            adapters.forEach { it.claimPending() }
            delegate.syncPendingChangesInternal(userId).getOrThrow()
        }

    suspend fun syncPendingChanges(userId: String): Result<Unit> = delegate.syncPendingChangesInternal(userId)

    suspend fun syncEntitiesToCloud(
        userId: String,
        chats: List<Chat>,
        messages: List<Message>,
    ): Result<Unit> =
        suspendRunCatching {
            delegate.assertSyncOwnerMatches(userId)
            val metadata = delegate.syncMetadata()
            val rawEntities = mutableListOf<Triple<String, String, Map<String, Any?>>>()
            for (chat in chats) {
                delegate.chatRawEntity(chat)?.let(rawEntities::add)
            }
            for (msg in messages) {
                delegate.messageRawEntity(msg)?.let(rawEntities::add)
            }
            // Chunk before encrypting: each chunk verifies its owner before any
            // encrypt call, and writeEntityBatches re-verifies before writing.
            rawEntities.chunked(500).forEach { chunk ->
                verifyPendingBatchOwner(ctx, userId, "syncEntitiesToCloud")
                val entities = mutableListOf<Pair<String, Map<String, Any?>>>()
                for ((collectionPath, entityId, data) in chunk) {
                    try {
                        val encrypted =
                            delegate.encryptEntity(
                                collectionPath = collectionPath,
                                entityId = entityId,
                                data = data,
                                metadata = metadata,
                            )
                        entities += "users/$userId/$collectionPath/$entityId" to encrypted
                    } catch (e: SensitiveBoundaryException) {
                        // Contained: this entity is skipped; the rest proceed.
                        emitSensitiveBoundaryFailure(ctx, e)
                    }
                }
                delegate.writeEntityBatches(userId, entities)
            }
        }.fold(
            onSuccess = { Result.success(Unit) },
            onFailure = { failure ->
                DebugLog.e(FirestoreSyncContext.TAG, "syncEntitiesToCloud failed", failure)
                Result.failure(failure)
            },
        )
}
