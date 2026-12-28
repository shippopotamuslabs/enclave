package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*
import com.google.firebase.firestore.DocumentSnapshot

internal class MessageSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<MessageWithFiles> {
    override val collectionPath: String = "messages"

    private val optionalsDelegate = MessageSyncHandlerOptionalsDelegate(ctx = ctx, collectionPath = collectionPath)

    private val mergeDelegate = MessageSyncHandlerMergeDelegate(ctx)

    override suspend fun repairForSync(entity: MessageWithFiles): MessageWithFiles {
        val repairedMessage = SensitiveEntityFieldEncryptors.encrypt(entity.message, ctx.sensitiveSelfHealer)
        if (repairedMessage == entity.message) return entity
        val repaired = entity.copy(message = repairedMessage)
        ctx.daos.messageDao.upsert(repairedMessage)
        return repaired
    }

    override suspend fun claimPending() = ctx.daos.messageDao.claimPending()

    override suspend fun getClaimedForSync() = ctx.daos.messageDao.getClaimedForSync()

    override suspend fun markSynced(entities: List<MessageWithFiles>) = ctx.daos.messageDao.markSynced(entities.map { it.message.id })

    override fun getEntityId(entity: MessageWithFiles): String = entity.message.id.value

    // Wire compatibility (slice G): pre-G clients have no FAILED/CANCELLED
    // enum entries; their mapper clamps unknown states to COMPLETE, so an
    // old install displays a failed turn as a success (accepted degradation
    // until the minimum client version covers slice G; no crash, and this
    // client re-reads its own rows as FAILED from failure_kind + state).
    override suspend fun toFirestore(local: MessageWithFiles): Map<String, Any?> {
        val entity = local.message
        val msgData =
            mutableMapOf<String, Any?>(
                "chat_id" to entity.chatId.value,
                "content" to entity.content.encryptedForFirestore(ctx, collectionPath, entity.id.value, "content"),
                "role" to entity.role.apiValue,
                "message_state" to entity.messageState.apiValue,
                "failure_kind" to entity.failureKind,
                "updated_at" to entity.updatedAt,
                "deleted" to entity.deleted,
            )
        optionalsDelegate.putLeadingPlainOptionals(msgData, entity)
        entity.imageUrisJson?.let {
            msgData["image_uris_json"] = it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "image_uris_json")
        }
        entity.thinkingDurationSeconds?.let { msgData["thinking_duration_seconds"] = it }
        optionalsDelegate.putEncryptedOptionals(msgData, entity)
        optionalsDelegate.putTrailingPlainOptionals(msgData, entity)
        entity.generatedMediaPromptsJson?.let {
            msgData["generated_media_prompts_json"] =
                it.encryptedForFirestore(ctx, collectionPath, entity.id.value, "generated_media_prompts_json")
        }

        return msgData
    }

    override fun fromFirestore(doc: DocumentSnapshot): MessageWithFiles? =
        MessageFirestoreMapper.fromDocument(ctx, doc)?.let { MessageWithFiles(it, emptyList()) }

    override suspend fun upsertLocal(
        entity: MessageWithFiles,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        val existing = ctx.daos.messageDao.getMessageById(entity.message.id)
        mergeDelegate.staleEchoSkip(entity, existing)?.let { return it }
        mergeDelegate.liveGenerationSkip(entity, existing)?.let { return it }
        mergeDelegate.missingParentSkipFor(entity)?.let { return it }
        if (mergeDelegate.shouldOverwrite(entity, existing, overwrite)) {
            mergeDelegate.applyOverwrite(entity, existing)
        } else if (existing != null && entity.message.updatedAt == existing.message.updatedAt) {
            mergeDelegate.applySameTimestamp(entity, existing)
        } else {
            DebugLog.d(
                FirestoreSyncContext.TAG,
                "Message ${entity.message.id.value} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        val messageId = MessageId(id)
        ctx.daos.messageDao.softDeleteById(messageId, System.currentTimeMillis())
        // Soft-delete linked documents too (documents are tied to messages via message_id).
        ctx.daos.libraryItemMutationDao.softDeleteDocgenByMessageId(messageId)
    }
}
