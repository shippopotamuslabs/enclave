package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.DecryptedFirestoreField
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.getDecryptedFirestoreField
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.reencryptForFirestore
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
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

    override suspend fun claimPending() = ctx.daos.libraryItemSyncDao.claimPendingBySegment(LibrarySegment.MEDIA.name)

    override suspend fun getClaimedForSync() = ctx.daos.libraryItemSyncDao.getClaimedForSyncBySegment(LibrarySegment.MEDIA.name)

    override suspend fun markSynced(entities: List<LibraryItemEntity>) =
        ctx.daos.libraryItemSyncDao.markSynced(entities.map { it.id })

    override fun getEntityId(entity: LibraryItemEntity) = entity.id

    override suspend fun toFirestore(local: LibraryItemEntity): Map<String, Any?> {
        val promptValue = local.prompt ?: local.title
        return mapOf(
            "prompt" to
                promptValue.reencryptForFirestore(
                    ctx = ctx,
                    binding =
                        RoomFieldBinding(
                            LibraryLegacyAadRegistry.ITEM_OWNER,
                            if (local.prompt != null) "prompt" else "title",
                            local.id,
                        ),
                    collectionPath = collectionPath,
                    firestoreSnakeField = "prompt",
                ),
            "media_type" to (local.mediaType ?: "IMAGE"),
            "source_kind" to local.sourceKind,
            "mime_type" to local.mimeType,
            "size_bytes" to local.sizeBytes,
            "content_hash" to local.contentHash,
            "pinned_in_library" to local.pinnedInLibrary,
            "pinned_to_history" to local.pinnedToHistory,
            "created_at" to local.createdAt,
            "album_id" to local.folderId,
            "remote_url" to
                local.remoteUrl?.reencryptForFirestore(
                    ctx = ctx,
                    binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "remoteUrl", local.id),
                    collectionPath = collectionPath,
                    firestoreSnakeField = "remote_url",
                ),
            "remote_thumbnail_url" to
                local.remotePreviewUrl?.reencryptForFirestore(
                    ctx = ctx,
                    binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "remotePreviewUrl", local.id),
                    collectionPath = collectionPath,
                    firestoreSnakeField = "remote_thumbnail_url",
                ),
            "updated_at" to local.updatedAt,
            "deleted" to local.deleted,
        )
    }

    override fun fromFirestore(doc: DocumentSnapshot): LibraryItemEntity? {
        val remoteUrlField = doc.getDecryptedFirestoreField(ctx, "remote_url")
        val remotePreviewField = doc.getDecryptedFirestoreField(ctx, "remote_thumbnail_url")
        val promptField = doc.getDecryptedFirestoreField(ctx, "prompt")
        if (remoteUrlField is DecryptedFirestoreField.Failed ||
            remotePreviewField is DecryptedFirestoreField.Failed ||
            promptField is DecryptedFirestoreField.Failed
        ) {
            return null
        }
        val remoteUrl = (remoteUrlField as? DecryptedFirestoreField.Value)?.plaintext
        val remotePreviewUrl = (remotePreviewField as? DecryptedFirestoreField.Value)?.plaintext
        val prompt = (promptField as? DecryptedFirestoreField.Value)?.plaintext ?: ""
        val plain = buildMediaEntity(doc, prompt, remoteUrl, remotePreviewUrl)
        return SensitiveEntityFieldEncryptors.encrypt(plain, ctx.sensitiveSelfHealer)
    }

    override suspend fun upsertLocal(
        entity: LibraryItemEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        delegate.albumParentSkip(entity)?.let { return it }
        val existing = ctx.daos.libraryItemDao.getItemById(entity.id)
        if (existing == null || entity.updatedAt > existing.updatedAt) {
            ctx.daos.libraryItemDao.insertItem(delegate.mergedMedia(entity, existing, doc))
        } else if (entity.updatedAt == existing.updatedAt) {
            delegate.applySameTimestamp(entity, existing, doc)
        } else {
            DebugLog.d(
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

private fun buildMediaEntity(
    doc: DocumentSnapshot,
    prompt: String,
    remoteUrl: String?,
    remotePreviewUrl: String?,
): LibraryItemEntity {
    val mediaType = doc.getString("media_type") ?: "IMAGE"
    val sourceKind = doc.getString("source_kind")?.takeIf { it.isNotBlank() } ?: LibrarySourceKind.STUDIO_MEDIA.name
    val mimeType =
        doc.getString("mime_type")?.takeIf { it.isNotBlank() }
            ?: LibraryMimeResolver.mimeTypeForMediaType(mediaType)
    val updatedAt = doc.getLong("updated_at") ?: 0L
    return LibraryItemEntity(
        id = doc.id,
        title = prompt,
        mimeType = mimeType,
        sizeBytes = doc.getLong("size_bytes") ?: 0L,
        contentHash = doc.getString("content_hash"),
        segment = LibrarySegment.MEDIA.name,
        folderId = doc.getString("album_id"),
        pinnedInLibrary = doc.getBoolean("pinned_in_library") ?: false,
        pinnedToHistory = doc.getBoolean("pinned_to_history") ?: false,
        createdAt = doc.getLong("created_at") ?: System.currentTimeMillis(),
        modifiedAt = updatedAt,
        sourceKind = sourceKind,
        syncStatus = if (remoteUrl != null) "UPLOADED" else "PENDING_UPLOAD",
        localUri = remoteUrl ?: "",
        remoteUrl = remoteUrl,
        remotePreviewUrl = remotePreviewUrl,
        prompt = prompt,
        mediaType = mediaType,
        updatedAt = updatedAt,
        deleted = doc.getBoolean("deleted") ?: false,
        pendingSync = 0,
    )
}
