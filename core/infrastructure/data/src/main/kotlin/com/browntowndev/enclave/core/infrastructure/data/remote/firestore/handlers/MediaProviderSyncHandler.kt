package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*
import com.google.firebase.firestore.DocumentSnapshot

internal class MediaProviderSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<MediaProviderEntity> {
    override suspend fun repairForSync(entity: MediaProviderEntity): MediaProviderEntity {
        val repaired = SensitiveEntityFieldEncryptors.encrypt(entity, ctx.sensitiveSelfHealer)
        if (repaired == entity) return entity
        persistRepaired(repaired)
        return repaired
    }

    private suspend fun persistRepaired(entity: MediaProviderEntity) {
        ctx.daos.mediaProviderDao.upsert(entity)
    }

    override val collectionPath = "media_providers"

    override suspend fun claimPending() = ctx.daos.mediaProviderDao.claimPending()

    override suspend fun getClaimedForSync() = ctx.daos.mediaProviderDao.getClaimedForSync()

    override suspend fun markSynced(entities: List<MediaProviderEntity>) = ctx.daos.mediaProviderDao.markSynced(entities.map { it.id })

    override fun getEntityId(entity: MediaProviderEntity) = entity.id

    override suspend fun toFirestore(local: MediaProviderEntity) =
        mapOf(
            "display_name" to local.displayName.encryptedForFirestore(ctx, collectionPath, local.id, "display_name"),
            "provider" to local.provider.name,
            "capability" to local.capability.name,
            "model_name" to local.modelName?.let { it.encryptedForFirestore(ctx, collectionPath, local.id, "model_name") },
            "base_url" to local.baseUrl?.let { it.encryptedForFirestore(ctx, collectionPath, local.id, "base_url") },
            "credential_alias" to local.credentialAlias,
            "tasks_mask" to local.tasksMask,
            "updated_at" to local.updatedAt,
            "deleted" to local.deleted,
        )

    override fun fromFirestore(doc: DocumentSnapshot) =
        MediaProviderEntity(
            id = doc.id,
            displayName = doc.getEncryptedField(ctx, "display_name") ?: "",
            provider =
                com.browntowndev.enclave.domain.model.inference.ApiProvider
                    .valueOf(doc.getString("provider") ?: "OPENAI"),
            capability =
                com.browntowndev.enclave.domain.model.config.MediaCapability
                    .valueOf(doc.getString("capability") ?: "IMAGE"),
            modelName = doc.getEncryptedField(ctx, "model_name"),
            baseUrl = doc.getEncryptedField(ctx, "base_url"),
            credentialAlias = doc.getString("credential_alias") ?: "",
            tasksMask = doc.getLong("tasks_mask")?.toInt() ?: 0,
            updatedAt = doc.getLong("updated_at") ?: 0L,
            deleted = doc.getBoolean("deleted") ?: false,
        )

    override suspend fun upsertLocal(
        entity: MediaProviderEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        val existing = ctx.daos.mediaProviderDao.getMediaProvider(entity.id)
        if (existing == null || entity.updatedAt >= existing.updatedAt) {
            ctx.daos.mediaProviderDao.upsert(entity.copy(pendingSync = 0))
        } else {
            DebugLog.d(
                FirestoreSyncContext.TAG,
                "MediaProvider ${entity.id} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        ctx.daos.mediaProviderDao.softDeleteById(id)
    }
}
