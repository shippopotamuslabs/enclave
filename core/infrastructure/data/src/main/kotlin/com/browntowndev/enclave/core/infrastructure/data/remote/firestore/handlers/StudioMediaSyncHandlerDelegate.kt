package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.google.firebase.firestore.DocumentSnapshot

internal class StudioMediaSyncHandlerDelegate(
    private val ctx: FirestoreSyncContext,
) {
    suspend fun persistRepaired(entity: LibraryItemEntity) {
        ctx.daos.libraryItemDao.insertItem(entity)
    }

    suspend fun albumParentSkip(entity: LibraryItemEntity): UpsertLocalOutcome.Skipped? {
        val folderId = entity.folderId ?: return null
        return missingParentSkip(
            parentExists = ctx.daos.libraryFolderDao.existsByIdIncludingDeleted(folderId),
            entityKind = "StudioMedia",
            entityId = entity.id,
            parentKind = "StudioAlbum",
            parentId = folderId,
        )
    }

    /** Preserves local-only metadata and local device URI when merging a remote media record. */
    fun mergedMedia(
        entity: LibraryItemEntity,
        existing: LibraryItemEntity?,
        doc: DocumentSnapshot,
    ): LibraryItemEntity {
        if (existing == null) return entity.copy(pendingSync = 0)
        return entity.copy(
            localUri = resolveLocalUri(entity, existing, doc),
            stagingRemoteUrl = existing.stagingRemoteUrl ?: entity.stagingRemoteUrl,
            previewUri = existing.previewUri ?: entity.previewUri,
            sizeBytes = if (doc.contains("size_bytes")) entity.sizeBytes else existing.sizeBytes,
            contentHash = if (doc.contains("content_hash")) entity.contentHash else existing.contentHash,
            pinnedInLibrary = if (doc.contains("pinned_in_library")) entity.pinnedInLibrary else existing.pinnedInLibrary,
            pinnedToHistory = if (doc.contains("pinned_to_history")) entity.pinnedToHistory else existing.pinnedToHistory,
            lastOpenedAt = existing.lastOpenedAt ?: entity.lastOpenedAt,
            pendingSync = 0,
        )
    }

    private fun resolveLocalUri(
        entity: LibraryItemEntity,
        existing: LibraryItemEntity,
        doc: DocumentSnapshot,
    ): String {
        val existingRemote = decryptItemField(existing.id, "remoteUrl", existing.remoteUrl)
        val incomingRemote = decryptItemField(entity.id, "remoteUrl", entity.remoteUrl)
        val hashChanged = doc.contains("content_hash") && entity.contentHash != existing.contentHash
        val remoteReplaced = existingRemote != null && incomingRemote != null && incomingRemote != existingRemote
        if (hashChanged || remoteReplaced) return entity.localUri
        val existingPlain = decryptItemField(existing.id, "localUri", existing.localUri)
        if (!existingPlain.isNullOrBlank() && (existingPlain.startsWith("file://") || existingPlain.startsWith("content://"))) {
            return existing.localUri
        }
        return if (decryptItemField(entity.id, "localUri", entity.localUri).isNullOrBlank()) existing.localUri else entity.localUri
    }

    suspend fun applySameTimestamp(
        entity: LibraryItemEntity,
        existing: LibraryItemEntity,
        doc: DocumentSnapshot,
    ) {
        val merged = mergedMedia(entity, existing, doc)
        val mergedPlain = SensitiveEntityFieldEncryptors.decrypt(merged, ctx.sensitiveSelfHealer, null)
        val existingPlain = SensitiveEntityFieldEncryptors.decrypt(existing, ctx.sensitiveSelfHealer, null)
        if (mergedPlain != existingPlain.copy(pendingSync = 0)) {
            ctx.daos.libraryItemDao.insertItem(merged)
        }
    }

    private fun decryptItemField(
        entityId: String,
        field: String,
        value: String?,
    ): String? =
        LibraryLegacyAadRegistry.decryptField(
            healer = ctx.sensitiveSelfHealer,
            binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, field, entityId),
            value = value,
        )
}
