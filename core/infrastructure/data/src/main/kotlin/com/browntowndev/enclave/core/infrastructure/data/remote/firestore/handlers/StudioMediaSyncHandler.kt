package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.getEncryptedFieldForRoom
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.reencryptForFirestore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.google.firebase.firestore.DocumentSnapshot

internal class StudioMediaSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<LibraryItemEntity> {
    private val delegate = StudioMediaSyncHandlerDelegate(ctx)

    override suspend fun repairForSync(entity: LibraryItemEntity): LibraryItemEntity {
        val repaired = SensitiveEntityFieldEncryptors.encrypt(entity, ctx.sensitiveSelfHealer)
        if (repaired == entity) return entity
        delegate.persistRepaired(repaired)
        return repaired
    }

    override val collectionPath = "studio_gallery"

    override suspend fun claimPending() =
        ctx.daos.libraryItemSyncDao.claimPendingBySegmentAndSource("MEDIA", "STUDIO_MEDIA")

    override suspend fun getClaimedForSync() =
        ctx.daos.libraryItemSyncDao.getClaimedForSyncBySegmentAndSource("MEDIA", "STUDIO_MEDIA")

    override suspend fun markSynced(entities: List<LibraryItemEntity>) =
        ctx.daos.libraryItemSyncDao.markSynced(entities.map { it.id })

    override fun getEntityId(entity: LibraryItemEntity) = entity.id

    override suspend fun toFirestore(local: LibraryItemEntity): Map<String, Any?> {
        val promptValue = local.prompt ?: local.title
        return mapOf(
            "prompt" to
                promptValue.reencryptForFirestore(
                    ctx = ctx,
                    roomOwner = "LibraryItemEntity",
                    roomField = if (local.prompt != null) "prompt" else "title",
                    legacyRoomRefs = listOf("StudioMediaEntity" to "prompt"),
                    collectionPath = collectionPath,
                    entityId = local.id,
                    firestoreSnakeField = "prompt",
                ),
            "media_type" to (local.mediaType ?: "IMAGE"),
            "created_at" to local.createdAt,
            "album_id" to local.folderId,
            "remote_url" to
                local.remoteUrl?.reencryptForFirestore(
                    ctx = ctx,
                    roomOwner = "LibraryItemEntity",
                    roomField = "remoteUrl",
                    legacyRoomRefs = listOf("StudioMediaEntity" to "remoteUrl"),
                    collectionPath = collectionPath,
                    entityId = local.id,
                    firestoreSnakeField = "remote_url",
                ),
            "remote_thumbnail_url" to
                local.remotePreviewUrl?.reencryptForFirestore(
                    ctx = ctx,
                    roomOwner = "LibraryItemEntity",
                    roomField = "remotePreviewUrl",
                    legacyRoomRefs = listOf("StudioMediaEntity" to "remoteThumbnailUrl"),
                    collectionPath = collectionPath,
                    entityId = local.id,
                    firestoreSnakeField = "remote_thumbnail_url",
                ),
            "updated_at" to local.updatedAt,
            "deleted" to local.deleted,
        )
    }

    override fun fromFirestore(doc: DocumentSnapshot): LibraryItemEntity {
        val remoteUrl = doc.getEncryptedFieldForRoom(ctx, "remote_url", "LibraryItemEntity", "remoteUrl")
        val remotePreviewUrl = doc.getEncryptedFieldForRoom(ctx, "remote_thumbnail_url", "LibraryItemEntity", "remotePreviewUrl")
        val prompt = doc.getEncryptedFieldForRoom(ctx, "prompt", "LibraryItemEntity", "prompt") ?: ""
        val title = doc.getEncryptedFieldForRoom(ctx, "prompt", "LibraryItemEntity", "title") ?: ""
        val localUri = doc.getEncryptedFieldForRoom(ctx, "remote_url", "LibraryItemEntity", "localUri") ?: ""
        val mediaType = doc.getString("media_type") ?: "IMAGE"
        val updatedAt = doc.getLong("updated_at") ?: 0L

        return LibraryItemEntity(
            id = doc.id,
            title = title,
            mimeType = LibraryMimeResolver.mimeTypeForMediaType(mediaType),
            segment = "MEDIA",
            folderId = doc.getString("album_id"),
            createdAt = doc.getLong("created_at") ?: System.currentTimeMillis(),
            modifiedAt = updatedAt,
            sourceKind = "STUDIO_MEDIA",
            syncStatus = if (remoteUrl != null) "UPLOADED" else "PENDING_UPLOAD",
            localUri = localUri,
            remoteUrl = remoteUrl,
            remotePreviewUrl = remotePreviewUrl,
            prompt = prompt,
            mediaType = mediaType,
            updatedAt = updatedAt,
            deleted = doc.getBoolean("deleted") ?: false,
            pendingSync = 0,
        )
    }

    override suspend fun upsertLocal(
        entity: LibraryItemEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        delegate.albumParentSkip(entity)?.let { return it }
        val existing = ctx.daos.libraryItemDao.getItemById(entity.id)
        if (existing == null || entity.updatedAt > existing.updatedAt) {
            ctx.daos.libraryItemDao.insertItem(delegate.mergedMedia(entity, existing))
        } else if (entity.updatedAt == existing.updatedAt) {
            delegate.applySameTimestamp(entity, existing)
        } else {
            ctx.loggingPort.debug(
                FirestoreSyncContext.TAG,
                "StudioMedia ${entity.id} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        ctx.daos.libraryItemMutationDao.softDeleteByIds(listOf(id))
    }

    override fun shouldDelete(entity: LibraryItemEntity): Boolean = false
}
