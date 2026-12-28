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

internal class TtsProviderSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<TtsProviderEntity> {
    override suspend fun repairForSync(entity: TtsProviderEntity): TtsProviderEntity {
        val repaired = SensitiveEntityFieldEncryptors.encrypt(entity, ctx.sensitiveSelfHealer)
        if (repaired == entity) return entity
        persistRepaired(repaired)
        return repaired
    }

    private suspend fun persistRepaired(entity: TtsProviderEntity) {
        ctx.daos.ttsProviderDao.upsertTtsProvider(entity)
    }

    override val collectionPath = "tts_providers"

    override suspend fun claimPending() = ctx.daos.ttsProviderDao.claimPending()

    override suspend fun getClaimedForSync() = ctx.daos.ttsProviderDao.getClaimedForSync()

    override suspend fun markSynced(entities: List<TtsProviderEntity>) = ctx.daos.ttsProviderDao.markSynced(entities.map { it.id })

    override fun getEntityId(entity: TtsProviderEntity) = entity.id

    override suspend fun toFirestore(local: TtsProviderEntity) =
        VoiceProviderSyncMapping.toFirestore(
            ctx,
            collectionPath,
            local.id,
            local.toVoiceProviderFields(),
        )

    override fun fromFirestore(doc: DocumentSnapshot) =
        VoiceProviderSyncMapping.fromFirestore(ctx, doc).let { fields ->
            TtsProviderEntity(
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
        entity: TtsProviderEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        val existing = ctx.daos.ttsProviderDao.getTtsProvider(entity.id)
        if (existing == null || entity.updatedAt >= existing.updatedAt) {
            ctx.daos.ttsProviderDao.upsertTtsProvider(entity.copy(pendingSync = 0))
        } else {
            DebugLog.d(
                FirestoreSyncContext.TAG,
                "TtsProvider ${entity.id} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        ctx.daos.ttsProviderDao.softDeleteById(id)
    }
}
