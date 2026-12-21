package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.*
import com.google.firebase.firestore.DocumentSnapshot

internal class DefaultModelSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<DefaultModelEntity> {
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

    override fun fromFirestore(doc: DocumentSnapshot) =
        DefaultModelEntity(
            modelType = ModelType.valueOf(doc.id),
            localConfigId = doc.getString("local_config_id")?.let { LocalModelConfigurationId(it) },
            apiConfigId = doc.getString("api_config_id")?.let { ApiModelConfigurationId(it) },
            ttsProviderId = doc.getString("tts_provider_id")?.let { TtsProviderId(it) },
            mediaProviderId = doc.getString("media_provider_id")?.let { MediaProviderId(it) },
            liveVoiceProviderId = doc.getString("live_voice_provider_id")?.let { LiveVoiceProviderId(it) },
            source = doc.getString("source")?.let { runCatching { ModelSource.valueOf(it) }.getOrNull() },
            providedModelId = doc.getString("provided_model_id"),
            updatedAt = doc.getLong("updated_at") ?: 0L,
            deleted = doc.getBoolean("deleted") ?: false,
        )

    override suspend fun upsertLocal(
        entity: DefaultModelEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        missingParentSkipFor(entity)?.let { return it }
        val existing = ctx.daos.defaultModelsDao.getDefault(entity.modelType)
        if (existing == null || entity.updatedAt >= existing.updatedAt) {
            ctx.daos.defaultModelsDao.upsert(entity.copy(pendingSync = 0))
        } else {
            ctx.loggingPort.debug(
                FirestoreSyncContext.TAG,
                "DefaultModel ${entity.modelType.name} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    /**
     * [FirestoreSyncDependencyGraph.defaultModelsMissingReferencedParent] already guards
     * the event-applier path on the Firestore side; this handler instead checks the typed
     * slots for a local parent row, mirroring MessageSyncHandler. Entity requires exactly
     * one non-null slot, so at most one check fires; a blank slot id exists nowhere and
     * skips. Null slots apply as before.
     */
    private suspend fun missingParentSkipFor(entity: DefaultModelEntity): UpsertLocalOutcome.Skipped? {
        suspend fun check(
            parentKind: String,
            parentId: String,
            parentExists: suspend () -> Boolean,
        ): UpsertLocalOutcome.Skipped? =
            missingParentSkip(
                parentExists = parentExists(),
                entityKind = "DefaultModel",
                entityId = entity.modelType.name,
                parentKind = parentKind,
                parentId = parentId,
            )

        return entity.localConfigId?.let { id ->
            check("LocalModelConfig", id.value) { ctx.daos.localModelConfigurationsDao.existsByIdIncludingDeleted(id) }
        } ?: entity.apiConfigId?.let { id ->
            check("ApiModelConfig", id.value) { ctx.daos.apiModelConfigurationsDao.existsByIdIncludingDeleted(id) }
        } ?: entity.ttsProviderId?.let { id ->
            check("TtsProvider", id.value) { ctx.daos.ttsProviderDao.existsByIdIncludingDeleted(id.value) }
        } ?: entity.mediaProviderId?.let { id ->
            check("MediaProvider", id.value) { ctx.daos.mediaProviderDao.existsByIdIncludingDeleted(id.value) }
        } ?: entity.liveVoiceProviderId?.let { id ->
            check("LiveVoiceProvider", id.value) { ctx.daos.liveVoiceProviderDao.existsByIdIncludingDeleted(id.value) }
        }
    }

    override suspend fun deleteLocal(id: String) {
        ctx.daos.defaultModelsDao.softDeleteById(ModelType.valueOf(id))
    }
}
