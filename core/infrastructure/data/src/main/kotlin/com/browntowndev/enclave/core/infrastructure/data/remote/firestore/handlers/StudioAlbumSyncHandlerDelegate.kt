package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers
import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*

internal class StudioAlbumSyncHandlerDelegate(
    private val ctx: FirestoreSyncContext,
) {
    suspend fun persistRepaired(entity: StudioAlbumEntity) {
        ctx.daos.studioAlbumDao.upsertAlbum(
            id = entity.id,
            name = entity.name,
            pendingSync = entity.pendingSync,
            updatedAt = entity.updatedAt,
            deleted = entity.deleted,
        )
    }
}
