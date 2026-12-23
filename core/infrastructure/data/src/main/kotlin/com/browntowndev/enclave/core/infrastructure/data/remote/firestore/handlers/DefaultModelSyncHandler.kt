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

    /**
     * Decodes one remote document, or returns null (skip) when the document
     * cannot satisfy the entity invariant: unknown source values map to null
     * above, but a document carrying `provided_model_id` beside a null/unknown
     * source, a PROVIDED doc with a blank/missing catalog id or any FK, or a
     * non-PROVIDED doc whose FK count is not exactly one would throw
     * [IllegalArgumentException] in [DefaultModelEntity]'s init on every sync
     * attempt. Validation happens before construction so one bad document is
     * skipped with a warning and valid documents still apply. Legacy
     * null-source documents with exactly one FK and no provided id decode
     * exactly as before.
     */
    private data class DefaultModelIds(
        val localConfigId: LocalModelConfigurationId?,
        val apiConfigId: ApiModelConfigurationId?,
        val ttsProviderId: TtsProviderId?,
        val mediaProviderId: MediaProviderId?,
        val liveVoiceProviderId: LiveVoiceProviderId?,
        val source: ModelSource?,
        val providedModelId: String?,
    )

    private fun decodeIds(doc: DocumentSnapshot): DefaultModelIds =
        DefaultModelIds(
            localConfigId = doc.getString("local_config_id")?.let { LocalModelConfigurationId(it) },
            apiConfigId = doc.getString("api_config_id")?.let { ApiModelConfigurationId(it) },
            ttsProviderId = doc.getString("tts_provider_id")?.let { TtsProviderId(it) },
            mediaProviderId = doc.getString("media_provider_id")?.let { MediaProviderId(it) },
            liveVoiceProviderId = doc.getString("live_voice_provider_id")?.let { LiveVoiceProviderId(it) },
            source = doc.getString("source")?.let { runCatching { ModelSource.valueOf(it) }.getOrNull() },
            providedModelId = doc.getString("provided_model_id"),
        )

    private fun invalidReasonFor(
        ids: DefaultModelIds,
        fkCount: Int,
    ): String? =
        if (ids.source == ModelSource.PROVIDED) {
            when {
                ids.providedModelId.isNullOrBlank() -> "PROVIDED document has a blank or missing provided_model_id"
                fkCount != 0 -> "PROVIDED document carries $fkCount config FK(s)"
                else -> null
            }
        } else {
            when {
                ids.providedModelId != null -> "non-PROVIDED document carries provided_model_id"
                fkCount != 1 -> "non-PROVIDED document has $fkCount FK(s), expected exactly one"
                else -> null
            }
        }

    override fun fromFirestore(doc: DocumentSnapshot): DefaultModelEntity? {
        val ids = decodeIds(doc)
        val fkCount =
            listOf(ids.localConfigId, ids.apiConfigId, ids.ttsProviderId, ids.mediaProviderId, ids.liveVoiceProviderId)
                .count { it != null }
        val invalidReason = invalidReasonFor(ids = ids, fkCount = fkCount)
        if (invalidReason != null) {
            ctx.loggingPort.warning(
                FirestoreSyncContext.TAG,
                "Skipping invalid DefaultModel document ${doc.id}: $invalidReason",
            )
            return null
        }
        return DefaultModelEntity(
            modelType = ModelType.valueOf(doc.id),
            localConfigId = ids.localConfigId,
            apiConfigId = ids.apiConfigId,
            ttsProviderId = ids.ttsProviderId,
            mediaProviderId = ids.mediaProviderId,
            liveVoiceProviderId = ids.liveVoiceProviderId,
            source = ids.source,
            providedModelId = ids.providedModelId,
            updatedAt = doc.getLong("updated_at") ?: 0L,
            deleted = doc.getBoolean("deleted") ?: false,
        )
    }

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
     * slots for a local parent row, mirroring MessageSyncHandler. Non-PROVIDED entities
     * require exactly one non-null slot, so at most one check fires; a blank slot id
     * exists nowhere and skips. PROVIDED assignments legitimately carry zero slots
     * (catalog id only, no local parent row) and are handled by the explicit first
     * branch below rather than by falling through the elvis chain — a future source
     * variant must extend this dispatch deliberately instead of silently bypassing
     * the parent guard.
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

        // PROVIDED catalog assignments have no local parent row to guard.
        if (entity.source == ModelSource.PROVIDED) return null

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
