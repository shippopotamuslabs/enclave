package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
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
            val allEntities = mutableListOf<Pair<String, Map<String, Any?>>>()
            allEntities.addAll(chats.mapNotNull { chat -> delegate.chatEntity(userId = userId, chat = chat, metadata = metadata) })
            allEntities.addAll(messages.mapNotNull { msg -> delegate.messageEntity(userId = userId, msg = msg, metadata = metadata) })
            delegate.writeEntityBatches(userId, allEntities)
        }.fold(
            onSuccess = { Result.success(Unit) },
            onFailure = { failure ->
                DebugLog.e(FirestoreSyncContext.TAG, "syncEntitiesToCloud failed", failure)
                Result.failure(failure)
            },
        )
}
