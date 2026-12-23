package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers
import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*

internal class StudioMediaSyncHandlerDelegate(
    private val ctx: FirestoreSyncContext,
) {
    suspend fun persistRepaired(entity: StudioMediaEntity) {
        ctx.daos.studioMediaDao.insertMedia(entity)
    }

    suspend fun albumParentSkip(entity: StudioMediaEntity): UpsertLocalOutcome.Skipped? {
        val albumId = entity.albumId ?: return null
        return missingParentSkip(
            parentExists = ctx.daos.studioAlbumDao.existsByIdIncludingDeleted(albumId),
            entityKind = "StudioMedia",
            entityId = entity.id,
            parentKind = "StudioAlbum",
            parentId = albumId,
        )
    }

    /** Preserves the local path when the remote does not have a URL yet. */
    fun mergedMedia(
        entity: StudioMediaEntity,
        existing: StudioMediaEntity?,
    ): StudioMediaEntity {
        val mediaUri =
            if (entity.mediaUri.isBlank()) {
                existing?.mediaUri ?: entity.mediaUri
            } else {
                entity.mediaUri
            }
        return entity.copy(mediaUri = mediaUri, pendingSync = 0)
    }

    suspend fun applySameTimestamp(
        entity: StudioMediaEntity,
        existing: StudioMediaEntity,
    ) {
        val merged = mergedMedia(entity, existing)
        if (merged != existing.copy(pendingSync = 0)) {
            ctx.daos.studioMediaDao.insertMedia(merged)
        }
    }
}
