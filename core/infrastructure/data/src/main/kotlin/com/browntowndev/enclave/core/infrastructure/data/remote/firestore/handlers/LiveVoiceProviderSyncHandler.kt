package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.google.firebase.firestore.DocumentSnapshot

internal class LiveVoiceProviderSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<LiveVoiceProviderEntity> {
    override suspend fun repairForSync(entity: LiveVoiceProviderEntity): LiveVoiceProviderEntity {
        val repaired = SensitiveEntityFieldEncryptors.encrypt(entity, ctx.sensitiveSelfHealer)
        if (repaired == entity) return entity
        persistRepaired(repaired)
        return repaired
    }

    private suspend fun persistRepaired(entity: LiveVoiceProviderEntity) {
        ctx.daos.liveVoiceProviderDao.upsertLiveVoiceProvider(entity)
    }

    override val collectionPath = "live_voice_providers"

    override suspend fun claimPending() = ctx.daos.liveVoiceProviderDao.claimPending()

    override suspend fun getClaimedForSync() = ctx.daos.liveVoiceProviderDao.getClaimedForSync()

    override suspend fun markSynced(entities: List<LiveVoiceProviderEntity>) =
        ctx.daos.liveVoiceProviderDao.markSynced(entities.map { it.id })

    override fun getEntityId(entity: LiveVoiceProviderEntity) = entity.id

    override suspend fun toFirestore(local: LiveVoiceProviderEntity) =
        VoiceProviderSyncMapping.toFirestore(
            ctx,
            collectionPath,
            local.id,
            local.toVoiceProviderFields(),
        )

    override fun fromFirestore(doc: DocumentSnapshot) =
        VoiceProviderSyncMapping.fromFirestore(ctx, doc).let { fields ->
            LiveVoiceProviderEntity(
                id = doc.id,
                displayName = fields.displayName,
                provider = fields.provider,
                voiceName = fields.voiceName,
                modelName = fields.modelName,
                baseUrl = fields.baseUrl,
                credentialAlias = fields.credentialAlias,
                updatedAt = fields.updatedAt,
                deleted = fields.deleted,
            )
        }

    override suspend fun upsertLocal(
        entity: LiveVoiceProviderEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        val existing = ctx.daos.liveVoiceProviderDao.getLiveVoiceProvider(entity.id)
        if (existing == null || entity.updatedAt >= existing.updatedAt) {
            ctx.daos.liveVoiceProviderDao.upsertLiveVoiceProvider(entity.copy(pendingSync = 0))
        } else {
            DebugLog.d(
                FirestoreSyncContext.TAG,
                "LiveVoiceProvider ${entity.id} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        ctx.daos.liveVoiceProviderDao.softDeleteById(id)
    }
}
