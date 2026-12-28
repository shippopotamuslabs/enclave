package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.ExpectedSkipSyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.inference.*
import com.google.firebase.firestore.DocumentSnapshot

internal class DefaultModelSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<DefaultModelEntity>,
    ExpectedSkipSyncAdapter {
    private val delegate = DefaultModelSyncHandlerDelegate(ctx)

    override val collectionPath = "default_models"

    override suspend fun claimPending() = ctx.daos.defaultModelsDao.claimPending()

    override suspend fun getClaimedForSync() = ctx.daos.defaultModelsDao.getClaimedForSync()

    override suspend fun markSynced(entities: List<DefaultModelEntity>) =
        ctx.daos.defaultModelsDao.markSynced(entities.map { it.modelType })

    override fun getEntityId(entity: DefaultModelEntity) = entity.modelType.name

    override suspend fun toFirestore(local: DefaultModelEntity) =
        mapOf(
            "local_config_id" to local.localConfigId?.value,
            "api_config_id" to local.apiConfigId?.value,
            "tts_provider_id" to local.ttsProviderId?.value,
            "media_provider_id" to local.mediaProviderId?.value,
            "live_voice_provider_id" to local.liveVoiceProviderId?.value,
            "source" to local.source?.name,
            "provided_model_id" to local.providedModelId,
            "updated_at" to local.updatedAt,
            "deleted" to local.deleted,
        )

    override fun isExpectedSkip(doc: DocumentSnapshot): Boolean = resolveDefaultModelType(doc.id) == null

    override fun fromFirestore(doc: DocumentSnapshot): DefaultModelEntity? {
        val ids = delegate.decodeIds(doc)
        val fkCount =
            listOf(ids.localConfigId, ids.apiConfigId, ids.ttsProviderId, ids.mediaProviderId, ids.liveVoiceProviderId)
                .count { it != null }
        if (delegate.invalidReasonFor(ids = ids, fkCount = fkCount) != null) {
            return null
        }
        // Unknown document ids (including legacy FAST/THINKING documents)
        // return null here and are skipped by the outer boundary.
        val deleted = doc.getBoolean("deleted") ?: false
        val modelType = resolveDefaultModelType(doc.id) ?: return null
        return DefaultModelEntity(
            modelType = modelType,
            localConfigId = ids.localConfigId,
            apiConfigId = ids.apiConfigId,
            ttsProviderId = ids.ttsProviderId,
            mediaProviderId = ids.mediaProviderId,
            liveVoiceProviderId = ids.liveVoiceProviderId,
            source = ids.source,
            providedModelId = ids.providedModelId,
            updatedAt = doc.getLong("updated_at") ?: 0L,
            deleted = deleted,
        )
    }

    override suspend fun upsertLocal(
        entity: DefaultModelEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        delegate.missingParentSkipFor(entity)?.let { return it }
        val existing = ctx.daos.defaultModelsDao.getDefault(entity.modelType)
        if (existing == null || entity.updatedAt >= existing.updatedAt) {
            ctx.daos.defaultModelsDao.upsert(entity.copy(pendingSync = 0))
        } else {
            DebugLog.d(
                FirestoreSyncContext.TAG,
                "DefaultModel ${entity.modelType.name} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        // Unknown future document ids are tolerated (skip with a log)
        // instead of throwing on valueOf.
        val modelType =
            resolveDefaultModelType(id) ?: run {
                DebugLog.w(
                    FirestoreSyncContext.TAG,
                    "Skipping DefaultModel delete for unknown document id $id",
                )
                return
            }
        ctx.daos.defaultModelsDao.softDeleteById(modelType)
    }
}

private fun resolveDefaultModelType(docId: String): ModelType? =
    ModelType.entries.firstOrNull { it.name == docId }
