package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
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
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.google.firebase.firestore.DocumentSnapshot

internal class StudioAlbumSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<LibraryFolderEntity> {
    private val delegate = StudioAlbumSyncHandlerDelegate(ctx)

    override suspend fun repairForSync(entity: LibraryFolderEntity): LibraryFolderEntity {
        val repaired = SensitiveEntityFieldEncryptors.encrypt(entity, ctx.sensitiveSelfHealer)
        if (repaired == entity) return entity
        delegate.persistRepaired(repaired)
        return repaired
    }

    override val collectionPath = "studio_albums"

    override suspend fun claimPending() = ctx.daos.libraryFolderDao.claimPendingAll()

    override suspend fun getClaimedForSync() = ctx.daos.libraryFolderDao.getClaimedForSyncAll()

    override suspend fun markSynced(entities: List<LibraryFolderEntity>) =
        ctx.daos.libraryFolderDao.markSynced(entities.map { it.id })

    override fun getEntityId(entity: LibraryFolderEntity) = entity.id

    override suspend fun toFirestore(local: LibraryFolderEntity) =
        mapOf(
            "name" to
                local.name.reencryptForFirestore(
                    ctx = ctx,
                    binding = RoomFieldBinding(LibraryLegacyAadRegistry.FOLDER_OWNER, "name", local.id),
                    collectionPath = collectionPath,
                    firestoreSnakeField = "name",
                ),
            "segment" to local.segment,
            "updated_at" to local.updatedAt,
            "deleted" to local.deleted,
        )

    override fun fromFirestore(doc: DocumentSnapshot): LibraryFolderEntity? {
        val name =
            when (val field = doc.getDecryptedFirestoreField(ctx, "name")) {
                is DecryptedFirestoreField.Value -> field.plaintext
                DecryptedFirestoreField.Absent -> ""
                DecryptedFirestoreField.Failed -> return null
            }
        val updatedAt = doc.getLong("updated_at") ?: 0L
        val segment = doc.getString("segment")?.takeIf { it.isNotBlank() } ?: LibrarySegment.MEDIA.name
        val plain =
            LibraryFolderEntity(
                id = doc.id,
                name = name,
                segment = segment,
                createdAt = updatedAt,
                updatedAt = updatedAt,
                deleted = doc.getBoolean("deleted") ?: false,
                pendingSync = 0,
            )
        return SensitiveEntityFieldEncryptors.encrypt(plain, ctx.sensitiveSelfHealer)
    }

    override suspend fun upsertLocal(
        entity: LibraryFolderEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        val existing = ctx.daos.libraryFolderDao.getFolderById(entity.id)
        if (existing == null || entity.updatedAt >= existing.updatedAt) {
            ctx.daos.libraryFolderDao.upsertFolder(
                id = entity.id,
                name = entity.name,
                segment = entity.segment,
                createdAt = existing?.createdAt ?: entity.createdAt,
                updatedAt = entity.updatedAt,
                pendingSync = 0,
                deleted = entity.deleted,
            )
        } else {
            DebugLog.d(
                FirestoreSyncContext.TAG,
                "StudioAlbum ${entity.id} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        ctx.daos.libraryFolderDao.softDeleteById(id)
    }

    override fun shouldDelete(entity: LibraryFolderEntity): Boolean = false
}
