package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext

internal class StudioAlbumSyncHandlerDelegate(
    private val ctx: FirestoreSyncContext,
) {
    suspend fun persistRepaired(entity: LibraryFolderEntity) {
        ctx.daos.libraryFolderDao.upsertFolder(
            id = entity.id,
            name = entity.name,
            segment = entity.segment,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
            pendingSync = entity.pendingSync,
            deleted = entity.deleted,
        )
    }
}
