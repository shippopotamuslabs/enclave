package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.domain.util.sha256Hex
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*
import com.google.firebase.firestore.DocumentSnapshot

internal class MessageSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<MessageWithFiles> {
    override suspend fun repairForSync(entity: MessageWithFiles): MessageWithFiles {
        val repairedMessage = SensitiveEntityFieldEncryptors.encrypt(entity.message, ctx.sensitiveSelfHealer)
        if (repairedMessage == entity.message) return entity
        val repaired = entity.copy(message = repairedMessage)
        ctx.daos.messageDao.upsert(repairedMessage)
        return repaired
    }

    override val collectionPath: String = "messages"

    override suspend fun claimPending() = ctx.daos.messageDao.claimPending()

    override suspend fun getClaimedForSync() = ctx.daos.messageDao.getClaimedForSync()

    override suspend fun markSynced(entities: List<MessageWithFiles>) = ctx.daos.messageDao.markSynced(entities.map { it.message.id })

    override fun getEntityId(entity: MessageWithFiles): String = entity.message.id.value

    override suspend fun toFirestore(local: MessageWithFiles): Map<String, Any?> {
        val entity = local.message
        val msgData =
            mutableMapOf<String, Any?>(
                "chat_id" to entity.chatId.value,
                "content" to entity.content.encryptedForFirestore(ctx, collectionPath, entity.id.value, "content"),
                "role" to entity.role.apiValue,
                "message_state" to entity.messageState.apiValue,
                "updated_at" to entity.updatedAt,
                "deleted" to entity.deleted,
            )
        putLeadingPlainOptionals(msgData, entity)
        entity.imageUrisJson?.let {
            msgData["image_uris_json"] = it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "image_uris_json")
        }
        entity.thinkingDurationSeconds?.let { msgData["thinking_duration_seconds"] = it }
        putEncryptedOptionals(msgData, entity)
        putTrailingPlainOptionals(msgData, entity)
        entity.generatedMediaPromptsJson?.let {
            msgData["generated_media_prompts_json"] =
                it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "generated_media_prompts_json")
        }

        return msgData
    }

    private fun putLeadingPlainOptionals(
        msgData: MutableMap<String, Any?>,
        entity: MessageEntity,
    ) {
        entity.createdAt?.let { msgData["created_at"] = it }
        entity.modelType?.let { msgData["model_type"] = it.name }
        entity.userMessageId?.let { msgData["user_message_id"] = it.value }
    }

    private fun putEncryptedOptionals(
        msgData: MutableMap<String, Any?>,
        entity: MessageEntity,
    ) {
        entity.thinkingRaw?.let {
            msgData["thinking_raw"] = it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "thinking_raw")
        }
        // thinking_start_time / thinking_end_time / pipeline_step sit between
        // thinking_raw and artifacts_json in the original field order.
        putThinkingTimingOptionals(msgData, entity)
        entity.artifactsJson?.let {
            msgData["artifacts_json"] = it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "artifacts_json")
        }
        entity.generatedMediaUrisJson?.let {
            msgData["generated_media_uris_json"] =
                it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "generated_media_uris_json")
        }
        entity.generatedMediaAssetIdsJson?.let {
            msgData["generated_media_asset_ids_json"] =
                it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "generated_media_asset_ids_json")
        }
    }

    private fun putThinkingTimingOptionals(
        msgData: MutableMap<String, Any?>,
        entity: MessageEntity,
    ) {
        entity.thinkingStartTime?.let { msgData["thinking_start_time"] = it }
        entity.thinkingEndTime?.let { msgData["thinking_end_time"] = it }
        entity.pipelineStep?.let { msgData["pipeline_step"] = it.name }
    }

    private fun putTrailingPlainOptionals(
        msgData: MutableMap<String, Any?>,
        entity: MessageEntity,
    ) {
        entity.generatedMediaTypesJson?.let { msgData["generated_media_types_json"] = it }
    }

    override fun fromFirestore(doc: DocumentSnapshot): MessageWithFiles? =
        MessageFirestoreMapper.fromDocument(ctx, doc)?.let { MessageWithFiles(it, emptyList()) }

    override suspend fun upsertLocal(
        entity: MessageWithFiles,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        val existing = ctx.daos.messageDao.getMessageById(entity.message.id)
        staleEchoSkip(entity, existing)?.let { return it }
        liveGenerationSkip(entity, existing)?.let { return it }
        missingParentSkipFor(entity)?.let { return it }
        if (shouldOverwrite(entity, existing, overwrite)) {
            applyOverwrite(entity, existing)
        } else if (existing != null && entity.message.updatedAt == existing.message.updatedAt) {
            applySameTimestamp(entity, existing)
        } else {
            ctx.loggingPort.debug(
                FirestoreSyncContext.TAG,
                "Message ${entity.message.id.value} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    /**
     * Stale same-device echo guard: an overwrite request whose updatedAt is strictly older
     * than the local row would clobber a newer in-flight write (e.g. COMPLETE) and reset
     * pendingSync, causing it to never re-upload. Skip the upsert in that case.
     */
    private fun staleEchoSkip(
        entity: MessageWithFiles,
        existing: MessageWithFiles?,
    ): UpsertLocalOutcome? {
        if (existing == null || entity.message.updatedAt >= existing.message.updatedAt) return null
        ctx.loggingPort.debug(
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
    private fun liveGenerationSkip(
        entity: MessageWithFiles,
        existing: MessageWithFiles?,
    ): UpsertLocalOutcome? {
        if (existing == null || existing.message.messageState == MessageState.COMPLETE) return null
        ctx.loggingPort.debug(
            FirestoreSyncContext.TAG,
            "Message ${entity.message.id.value} local in transient state " +
                "${existing.message.messageState}, skipping live echo overwrite",
        )
        return UpsertLocalOutcome.Applied
    }

    private fun shouldOverwrite(
        entity: MessageWithFiles,
        existing: MessageWithFiles?,
        overwrite: Boolean,
    ): Boolean = overwrite || existing == null || entity.message.updatedAt > existing.message.updatedAt

    private suspend fun applyOverwrite(
        entity: MessageWithFiles,
        existing: MessageWithFiles?,
    ) {
        ctx.daos.messageDao.upsert(mergedMessage(entity, preservedArtifactsJson = existing?.message?.artifactsJson))
        enqueueEmbeddingIfContentChanged(entity)
    }

    private suspend fun applySameTimestamp(
        entity: MessageWithFiles,
        existing: MessageWithFiles,
    ) {
        val merged = mergedMessage(entity, preservedArtifactsJson = existing.message.artifactsJson)
        if (merged != existing.message.copy(pendingSync = 0)) {
            ctx.daos.messageDao.upsert(merged)
        }
    }

    /** Preserves local artifacts_json until Task 4 migration is complete. */
    private fun mergedMessage(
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

    private suspend fun enqueueEmbeddingIfContentChanged(entity: MessageWithFiles) {
        val hash = entity.message.content.sha256Hex()
        val existingMeta = ctx.daos.embeddingDao.getEmbeddingMetadata(entity.message.id.value)
        if (existingMeta?.contentHash != hash) {
            ctx.embeddingCoordinator.enqueueMessage(entity.message.id.value)
        }
    }

    private suspend fun missingParentSkipFor(entity: MessageWithFiles): UpsertLocalOutcome.Skipped? {
        missingParentSkip(
            parentExists = ctx.daos.chatDao.existsByIdIncludingDeleted(entity.message.chatId),
            entityKind = "Message", entityId = entity.message.id.value,
            parentKind = "Chat", parentId = entity.message.chatId.value,
        )?.let { return it }
        val userMessageId = entity.message.userMessageId
        if (userMessageId != null && userMessageId != entity.message.id) {
            missingParentSkip(
                parentExists = ctx.daos.messageDao.existsByIdIncludingDeleted(userMessageId),
                entityKind = "Message", entityId = entity.message.id.value,
                parentKind = "Message", parentId = userMessageId.value,
            )?.let { return it }
        }
        return null
    }

    override suspend fun deleteLocal(id: String) {
        val messageId = MessageId(id)
        ctx.daos.messageDao.softDeleteById(messageId, System.currentTimeMillis())
        // Soft-delete linked documents too (documents are tied to messages via message_id).
        ctx.daos.documentDao.softDeleteByMessageId(messageId)
    }
}
