package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.DecryptedFirestoreField
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.getDecryptedFirestoreField
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.reencryptForFirestore
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.google.firebase.firestore.DocumentSnapshot

/**
 * Syncs living-document interactive state records (ENC-1088) to
 * `library_item_states`. Merge is last-write-wins by `updated_at`; the
 * winner's row is stored without a pending flag so it does not re-upload.
 */
internal class LibraryItemStateSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<LibraryItemStateEntity> {
    override val collectionPath: String = COLLECTION_PATH

    override suspend fun claimPending() {
        ctx.daos.libraryItemStateDao.claimPendingStates()
    }

    override suspend fun getClaimedForSync(): List<LibraryItemStateEntity> = ctx.daos.libraryItemStateDao.getClaimedStates()

    override suspend fun markSynced(entities: List<LibraryItemStateEntity>) {
        entities.forEach { entity -> ctx.daos.libraryItemStateDao.markStateSynced(entity.itemId) }
    }

    override fun getEntityId(entity: LibraryItemStateEntity): String = entity.itemId

    override suspend fun toFirestore(local: LibraryItemStateEntity): Map<String, Any?> =
        mapOf(
            "state_json" to
                local.stateJson?.let { stored ->
                    stored.reencryptForFirestore(
                        ctx = ctx,
                        binding = RoomFieldBinding(STATE_OWNER, "stateJson", local.itemId),
                        collectionPath = COLLECTION_PATH,
                        firestoreSnakeField = "state_json",
                    )
                },
            "updated_at" to local.updatedAt,
            "deleted" to (local.deleted == 1),
        )

    override fun fromFirestore(doc: DocumentSnapshot): LibraryItemStateEntity? {
        val itemId = doc.getString("library_item_id") ?: doc.id
        val updatedAt = doc.getLong("updated_at") ?: 0L
        val deleted = doc.getBoolean("deleted") ?: false
        val decrypted = doc.getDecryptedFirestoreField(ctx, "state_json")
        if (decrypted is DecryptedFirestoreField.Failed) return null
        val plain =
            LibraryItemStateEntity(
                itemId = itemId,
                stateJson = (decrypted as? DecryptedFirestoreField.Value)?.plaintext,
                updatedAt = updatedAt,
                pendingSync = 0,
                syncStatus = "SYNCED",
                deleted = if (deleted) 1 else 0,
            )
        return SensitiveEntityFieldEncryptors.encrypt(plain, ctx.sensitiveSelfHealer)
    }

    override suspend fun upsertLocal(
        entity: LibraryItemStateEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        val existing = ctx.daos.libraryItemStateDao.getStateIncludingDeleted(entity.itemId)
        val incomingWins =
            existing == null ||
                entity.updatedAt > existing.updatedAt ||
                (entity.updatedAt == existing.updatedAt && decryptedJson(entity) != decryptedJson(existing))
        if (incomingWins) {
            ctx.daos.libraryItemStateDao.upsertState(entity.copy(pendingSync = 0, syncStatus = "SYNCED"))
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        ctx.daos.libraryItemStateDao.softDeleteStatesForItems(listOf(id))
    }

    private fun decryptedJson(entity: LibraryItemStateEntity): String? =
        SensitiveEntityFieldEncryptors.decrypt(entity, ctx.sensitiveSelfHealer, null).stateJson

    private companion object {
        const val COLLECTION_PATH: String = "library_item_states"
        const val STATE_OWNER: String = "LibraryItemStateEntity"
    }
}
