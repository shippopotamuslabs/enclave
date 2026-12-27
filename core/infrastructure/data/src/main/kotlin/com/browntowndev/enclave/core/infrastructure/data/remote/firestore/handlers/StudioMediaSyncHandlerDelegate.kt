package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext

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

    /** Preserves the local path when the remote does not have a URL yet. */
    fun mergedMedia(
        entity: LibraryItemEntity,
        existing: LibraryItemEntity?,
    ): LibraryItemEntity {
        val localUri =
            if (entity.localUri.isBlank()) {
                existing?.localUri ?: entity.localUri
            } else {
                entity.localUri
            }
        return entity.copy(
            localUri = localUri,
            pinnedInLibrary = existing?.pinnedInLibrary ?: entity.pinnedInLibrary,
            pinnedToHistory = existing?.pinnedToHistory ?: entity.pinnedToHistory,
            lastOpenedAt = existing?.lastOpenedAt ?: entity.lastOpenedAt,
            pendingSync = 0,
        )
    }

    suspend fun applySameTimestamp(
        entity: LibraryItemEntity,
        existing: LibraryItemEntity,
    ) {
        val merged = mergedMedia(entity, existing)
        if (merged != existing.copy(pendingSync = 0)) {
            ctx.daos.libraryItemDao.insertItem(merged)
        }
    }
}
