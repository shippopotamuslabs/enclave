package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.DocumentFirestoreMapper
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.reencryptForFirestore
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.google.firebase.firestore.DocumentSnapshot

internal class DocumentSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<LibraryItemEntity> {
    override suspend fun repairForSync(entity: LibraryItemEntity): LibraryItemEntity {
        val repaired = SensitiveEntityFieldEncryptors.encrypt(entity, ctx.sensitiveSelfHealer)
        if (repaired == entity) return entity
        ctx.daos.libraryItemDao.insertItem(repaired)
        return repaired
    }

    override val collectionPath = "documents"

    override suspend fun claimPending() = ctx.daos.libraryItemSyncDao.claimPendingBySegment("DOCUMENTS")

    override suspend fun getClaimedForSync() = ctx.daos.libraryItemSyncDao.getClaimedForSyncBySegment("DOCUMENTS")

    override suspend fun markSynced(entities: List<LibraryItemEntity>) =
        ctx.daos.libraryItemSyncDao.markSynced(entities.map { it.id })

    override fun getEntityId(entity: LibraryItemEntity) = entity.id

    override suspend fun toFirestore(local: LibraryItemEntity): Map<String, Any?> {
        val messageId = local.messageId
        val resolvedChatId =
            local.chatId?.value
                ?: messageId?.let { ctx.daos.messageDao.getMessageChatIdById(it)?.value }
        val jsonValue = if (local.sourceKind == "DOCGEN") (local.documentJson ?: "") else local.documentJson
        return buildMap {
            put("message_id", messageId?.value)
            put("chat_id", resolvedChatId)
            put("json", jsonValue?.reencryptDocField(ctx, local.id, "documentJson", "json"))
            put("title", local.title.reencryptDocField(ctx, local.id, "title", "title"))
            put("author", local.author?.reencryptDocField(ctx, local.id, "author", "author"))
            put("target_format", local.targetFormat?.name)
            put("source_kind", local.sourceKind)
            put("mime_type", local.mimeType)
            put("size_bytes", local.sizeBytes)
            put("content_hash", local.contentHash)
            put("folder_id", local.folderId)
            put("pinned_in_library", local.pinnedInLibrary)
            put("pinned_to_history", local.pinnedToHistory)
            put("session_id", local.sessionId)
            put("remote_url", local.remoteUrl?.reencryptDocField(ctx, local.id, "remoteUrl", "remote_url"))
            put("remote_preview_url", local.remotePreviewUrl?.reencryptDocField(ctx, local.id, "remotePreviewUrl", "remote_preview_url"))
            put("is_interactive_html", local.isInteractiveHtml)
            put("extracted_text", local.extractedText?.reencryptDocField(ctx, local.id, "extractedText", "extracted_text"))
            put("state_schema_json", local.stateSchemaJson)
            put("schema_version", local.schemaVersion)
            put("schema_hash", local.schemaHash)
            put("created_at", local.createdAt)
            put("updated_at", local.updatedAt)
            put("deleted", local.deleted)
        }
    }

    override fun fromFirestore(doc: DocumentSnapshot): LibraryItemEntity? = DocumentFirestoreMapper.fromDocument(ctx, doc)

    override suspend fun upsertLocal(
        entity: LibraryItemEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        missingDocumentParent(ctx, entity)?.let { return it }
        val existing = ctx.daos.libraryItemDao.getItemById(entity.id)
        val merged = mergedDocument(ctx, entity, existing, doc)
        when {
            existing == null || entity.updatedAt > existing.updatedAt -> applyNewerDocument(ctx, existing, merged)
            entity.updatedAt == existing.updatedAt -> applyEqualTimestampDocument(ctx, existing, merged)
            else ->
                ctx.loggingPort.debug(
                    FirestoreSyncContext.TAG,
                    "Document ${entity.id} local is newer or same age, skipping remote update",
                )
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        ctx.daos.libraryItemMutationDao.softDeleteByIds(listOf(id))
    }
}

private suspend fun missingDocumentParent(
    ctx: FirestoreSyncContext,
    entity: LibraryItemEntity,
): UpsertLocalOutcome.Skipped? {
    entity.messageId?.let { messageId ->
        missingParentSkip(
            parentExists = ctx.daos.messageDao.existsByIdIncludingDeleted(messageId),
            entityKind = "Document",
            entityId = entity.id,
            parentKind = "Message",
            parentId = messageId.value,
        )?.let { return it }
    }
    return entity.folderId?.let { folderId ->
        missingParentSkip(
            parentExists = ctx.daos.libraryFolderDao.existsByIdIncludingDeleted(folderId),
            entityKind = "Document",
            entityId = entity.id,
            parentKind = "LibraryFolder",
            parentId = folderId,
        )
    }
}

private suspend fun applyNewerDocument(
    ctx: FirestoreSyncContext,
    existing: LibraryItemEntity?,
    merged: LibraryItemEntity,
) {
    ctx.daos.libraryItemDao.insertItem(merged)
    val shouldEmbed =
        merged.sourceKind == "DOCGEN" &&
            (existing == null || decryptDocumentJson(ctx, existing) != decryptDocumentJson(ctx, merged))
    if (shouldEmbed) {
        ctx.embeddingCoordinator.enqueueDocument(merged.id)
    }
}

private suspend fun applyEqualTimestampDocument(
    ctx: FirestoreSyncContext,
    existing: LibraryItemEntity,
    merged: LibraryItemEntity,
) {
    val mergedPlain = SensitiveEntityFieldEncryptors.decrypt(merged, ctx.sensitiveSelfHealer, null)
    val existingPlain = SensitiveEntityFieldEncryptors.decrypt(existing, ctx.sensitiveSelfHealer, null)
    if (mergedPlain != existingPlain.copy(pendingSync = 0)) {
        ctx.daos.libraryItemDao.insertItem(merged)
        if (merged.sourceKind == "DOCGEN" && existingPlain.documentJson != mergedPlain.documentJson) {
            ctx.embeddingCoordinator.enqueueDocument(merged.id)
        }
    }
}

private fun String.reencryptDocField(
    ctx: FirestoreSyncContext,
    entityId: String,
    roomField: String,
    firestoreSnakeField: String,
): String =
    reencryptForFirestore(
        ctx = ctx,
        binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, roomField, entityId),
        collectionPath = "documents",
        firestoreSnakeField = firestoreSnakeField,
    )

private fun <T> DocumentSnapshot.pick(
    field: String,
    incoming: T,
    existing: T,
): T = if (contains(field)) incoming else existing

private fun mergedDocument(
    ctx: FirestoreSyncContext,
    entity: LibraryItemEntity,
    existing: LibraryItemEntity?,
    doc: DocumentSnapshot,
): LibraryItemEntity {
    if (existing == null) return entity.copy(pendingSync = 0)
    val (mergedLocalUri, mergedPreviewUri) = resolveMergedLocalUris(ctx, entity, existing, doc)
    return entity.copy(
        folderId = doc.pick("folder_id", entity.folderId, existing.folderId),
        pinnedInLibrary = doc.pick("pinned_in_library", entity.pinnedInLibrary, existing.pinnedInLibrary),
        pinnedToHistory = doc.pick("pinned_to_history", entity.pinnedToHistory, existing.pinnedToHistory),
        lastOpenedAt = existing.lastOpenedAt,
        sizeBytes = doc.pick("size_bytes", entity.sizeBytes, existing.sizeBytes),
        contentHash = doc.pick("content_hash", entity.contentHash, existing.contentHash),
        sessionId = doc.pick("session_id", entity.sessionId, existing.sessionId),
        previewUri = mergedPreviewUri,
        localUri = mergedLocalUri,
        remoteUrl = entity.remoteUrl ?: existing.remoteUrl,
        remotePreviewUrl = entity.remotePreviewUrl ?: existing.remotePreviewUrl,
        stagingRemoteUrl = existing.stagingRemoteUrl,
        syncStatus = if (entity.remoteUrl != null) "UPLOADED" else existing.syncStatus,
        isInteractiveHtml = doc.pick("is_interactive_html", entity.isInteractiveHtml, existing.isInteractiveHtml),
        extractedText = doc.pick("extracted_text", entity.extractedText, existing.extractedText),
        stateSchemaJson = doc.pick("state_schema_json", entity.stateSchemaJson, existing.stateSchemaJson),
        schemaVersion = doc.pick("schema_version", entity.schemaVersion, existing.schemaVersion),
        schemaHash = doc.pick("schema_hash", entity.schemaHash, existing.schemaHash),
        pendingSync = 0,
    )
}

private fun resolveMergedLocalUris(
    ctx: FirestoreSyncContext,
    entity: LibraryItemEntity,
    existing: LibraryItemEntity,
    doc: DocumentSnapshot,
): Pair<String, String?> {
    val hashChanged = doc.contains("content_hash") && entity.contentHash != existing.contentHash
    val incomingRemoteUrl = decryptItemField(ctx, entity.id, "remoteUrl", entity.remoteUrl)
    val existingRemoteUrl = decryptItemField(ctx, entity.id, "remoteUrl", existing.remoteUrl)
    val incomingPreviewUrl = decryptItemField(ctx, entity.id, "remotePreviewUrl", entity.remotePreviewUrl)
    val existingPreviewUrl = decryptItemField(ctx, entity.id, "remotePreviewUrl", existing.remotePreviewUrl)
    val primaryChanged = hashChanged || (incomingRemoteUrl != null && incomingRemoteUrl != existingRemoteUrl)
    val previewChanged = hashChanged || (incomingPreviewUrl != null && incomingPreviewUrl != existingPreviewUrl)
    val localUri =
        if (primaryChanged) {
            LibraryLegacyAadRegistry.encryptField(
                healer = ctx.sensitiveSelfHealer,
                binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "localUri", entity.id),
                value = "",
            ) ?: ""
        } else {
            existing.localUri
        }
    val previewUri = if (previewChanged) null else existing.previewUri
    return localUri to previewUri
}

private fun decryptItemField(
    ctx: FirestoreSyncContext,
    entityId: String,
    field: String,
    value: String?,
): String? =
    LibraryLegacyAadRegistry.decryptField(
        healer = ctx.sensitiveSelfHealer,
        binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, field, entityId),
        value = value,
    )

private fun decryptDocumentJson(
    ctx: FirestoreSyncContext,
    entity: LibraryItemEntity,
): String? =
    LibraryLegacyAadRegistry.decryptField(
        healer = ctx.sensitiveSelfHealer,
        binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "documentJson", entity.id),
        value = entity.documentJson,
    )
