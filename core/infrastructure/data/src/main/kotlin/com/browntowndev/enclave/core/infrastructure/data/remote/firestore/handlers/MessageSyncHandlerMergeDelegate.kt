package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers
import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*
import com.browntowndev.enclave.domain.util.sha256Hex

internal class MessageSyncHandlerMergeDelegate(
    private val ctx: FirestoreSyncContext,
) {
    /**
     * Stale same-device echo guard: an overwrite request whose updatedAt is strictly older
     * than the local row would clobber a newer in-flight write (e.g. COMPLETE) and reset
     * pendingSync, causing it to never re-upload. Skip the upsert in that case.
     */
    fun staleEchoSkip(
        entity: MessageWithFiles,
        existing: MessageWithFiles?,
    ): UpsertLocalOutcome? {
        if (existing == null || entity.message.updatedAt >= existing.message.updatedAt) return null
        DebugLog.d(
            FirestoreSyncContext.TAG,
            "Message ${entity.message.id.value} stale echo " +
                "(incoming ${entity.message.updatedAt} < local ${existing.message.updatedAt}), " +
                "skipping overwrite",
        )
        return UpsertLocalOutcome.Applied
    }

    /**
     * Live-generation guard: when the local row is mid-generation (transient state) the
     * listener echo of our own upload arrives with the same updatedAt but a mapper-clamped
     * COMPLETE state. Letting it merge would briefly flip the UI to a "completed" message
     * (showing copy/share affordances) before the next streaming write flips it back to
     * THINKING/GENERATING — a visible flicker. Local placeholder is authoritative until the
     * session writes its terminal COMPLETE row.
     */
    fun liveGenerationSkip(
        entity: MessageWithFiles,
        existing: MessageWithFiles?,
    ): UpsertLocalOutcome? {
        if (existing == null || existing.message.messageState.isTerminal) return null
        DebugLog.d(
            FirestoreSyncContext.TAG,
            "Message ${entity.message.id.value} local in transient state " +
                "${existing.message.messageState}, skipping live echo overwrite",
        )
        return UpsertLocalOutcome.Applied
    }

    fun shouldOverwrite(
        entity: MessageWithFiles,
        existing: MessageWithFiles?,
        overwrite: Boolean,
    ): Boolean = overwrite || existing == null || entity.message.updatedAt > existing.message.updatedAt

    suspend fun applyOverwrite(
        entity: MessageWithFiles,
        existing: MessageWithFiles?,
    ) {
        ctx.daos.messageDao.upsert(mergedMessage(entity, preservedArtifactsJson = existing?.message?.artifactsJson))
        enqueueEmbeddingIfContentChanged(entity)
    }

    suspend fun applySameTimestamp(
        entity: MessageWithFiles,
        existing: MessageWithFiles,
    ) {
        val merged = mergedMessage(entity, preservedArtifactsJson = existing.message.artifactsJson)
        if (merged != existing.message.copy(pendingSync = 0)) {
            ctx.daos.messageDao.upsert(merged)
        }
    }

    /** Preserves local artifacts_json until Task 4 migration is complete. */
    fun mergedMessage(
        entity: MessageWithFiles,
        preservedArtifactsJson: String?,
    ): MessageEntity =
        entity.message.copy(
            artifactsJson =
                if (entity.message.artifactsJson.isNullOrBlank()) {
                    preservedArtifactsJson
                } else {
                    entity.message.artifactsJson
                },
            pendingSync = 0,
        )

    suspend fun enqueueEmbeddingIfContentChanged(entity: MessageWithFiles) {
        val hash = entity.message.content.sha256Hex()
        val existingMeta = ctx.daos.embeddingDao.getEmbeddingMetadata(entity.message.id.value)
        if (existingMeta?.contentHash != hash) {
            ctx.embeddingCoordinator.enqueueMessage(entity.message.id.value)
        }
    }

    suspend fun missingParentSkipFor(entity: MessageWithFiles): UpsertLocalOutcome.Skipped? {
        missingParentSkip(
            parentExists = ctx.daos.chatDao.existsByIdIncludingDeleted(entity.message.chatId),
            entityKind = "Message",
            entityId = entity.message.id.value,
            parentKind = "Chat",
            parentId = entity.message.chatId.value,
        )?.let { return it }
        val userMessageId = entity.message.userMessageId
        if (userMessageId != null && userMessageId != entity.message.id) {
            missingParentSkip(
                parentExists = ctx.daos.messageDao.existsByIdIncludingDeleted(userMessageId),
                entityKind = "Message",
                entityId = entity.message.id.value,
                parentKind = "Message",
                parentId = userMessageId.value,
            )?.let { return it }
        }
        return null
    }
}
