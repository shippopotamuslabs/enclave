package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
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
            localUri = resolvePreservedLocalUri(ctx, entity, existing, doc),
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
}
