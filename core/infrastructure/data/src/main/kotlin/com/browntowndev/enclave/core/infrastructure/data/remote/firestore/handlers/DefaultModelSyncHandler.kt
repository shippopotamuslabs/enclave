package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.ExpectedSkipSyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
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

    override fun isExpectedSkip(doc: DocumentSnapshot): Boolean {
        val ids = delegate.decodeIds(doc)
        val fkCount =
            listOf(ids.localConfigId, ids.apiConfigId, ids.ttsProviderId, ids.mediaProviderId, ids.liveVoiceProviderId)
                .count { it != null }
        if (delegate.invalidReasonFor(ids = ids, fkCount = fkCount) != null) return false
        return resolveDefaultModelType(doc.id, doc.getBoolean("deleted") ?: false) == null
    }

    override fun fromFirestore(doc: DocumentSnapshot): DefaultModelEntity? {
        val ids = delegate.decodeIds(doc)
        val fkCount =
            listOf(ids.localConfigId, ids.apiConfigId, ids.ttsProviderId, ids.mediaProviderId, ids.liveVoiceProviderId)
                .count { it != null }
        val invalidReason = delegate.invalidReasonFor(ids = ids, fkCount = fkCount)
        if (invalidReason != null) {
            ctx.loggingPort.warning(
                FirestoreSyncContext.TAG,
                "Skipping invalid DefaultModel document ${doc.id}: $invalidReason",
            )
            return null
        }
        // ENC-659 legacy tolerance (read path only): a live FAST document
        // maps to the DEFAULT row; a deleted FAST document stays on the
        // FAST row so it can never wipe the DEFAULT assignment (B-1). A
        // THINKING document decodes as THINKING and is captured into its
        // enabled set by upsertLocal instead of being stored as an
        // assignment. Unknown future document ids are skipped with a
        // warning rather than throwing, so one such document cannot kill
        // every sync.
        val deleted = doc.getBoolean("deleted") ?: false
        val modelType =
            resolveDefaultModelType(doc.id, deleted) ?: run {
                ctx.loggingPort.warning(
                    FirestoreSyncContext.TAG,
                    "Skipping DefaultModel document ${doc.id}: unknown model type",
                )
                return null
            }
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

    @Suppress("DEPRECATION")
    override suspend fun upsertLocal(
        entity: DefaultModelEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        delegate.missingParentSkipFor(entity)?.let { return it }
        // B-1 defense in depth: a deleted legacy FAST document targets
        // the FAST row only, even if the caller decoded it as DEFAULT.
        // The live FAST -> DEFAULT rewrite below applies to non-deleted
        // documents only.
        @Suppress("DEPRECATION")
        val effectiveEntity =
            if (doc.id == ModelType.FAST.name && entity.deleted) {
                entity.copy(modelType = ModelType.FAST)
            } else {
                entity
            }
        // ENC-659: a legacy THINKING document is not stored as an
        // assignment. Its config is captured into that source's enabled
        // set (same rules as startup capture), then a deleted THINKING
        // tombstone replaces any local row so the remote document ends
        // deleted. A live incoming document initiates that deletion
        // (pending_sync=1, fresh updated_at); an already-deleted incoming
        // document converges in place (pending_sync=0, incoming
        // updated_at preserved) so re-pulls never re-pend it. A capture
        // failure throws before the tombstone write, leaving state for a
        // later retry. Deleted THINKING documents (tombstones from
        // another device) capture too (M-1): their config ids ride along
        // on the tombstone, so skipping them would lose that capture
        // forever.
        if (effectiveEntity.modelType == ModelType.THINKING) {
            return upsertLegacyThinking(effectiveEntity, doc)
        }
        val existing = ctx.daos.defaultModelsDao.getDefault(effectiveEntity.modelType)
        if (existing == null || effectiveEntity.updatedAt >= existing.updatedAt) {
            ctx.daos.defaultModelsDao.upsert(effectiveEntity.copy(pendingSync = 0))
            // ENC-659: a legacy FAST document rewritten to the DEFAULT row
            // leaves a deleted FAST tombstone with pending_sync=1 so the
            // next push soft-deletes the FAST document (and the DEFAULT
            // row, marked pending_sync by the caller path below, pushes as
            // the DEFAULT document). The tombstone carries the same config
            // ids so it satisfies the entity invariant.
            if (doc.id == ModelType.FAST.name && !effectiveEntity.deleted) {
                ctx.daos.defaultModelsDao.upsert(
                    effectiveEntity.copy(
                        modelType = ModelType.FAST,
                        deleted = true,
                        pendingSync = 1,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                ctx.daos.defaultModelsDao.upsert(effectiveEntity.copy(pendingSync = 1))
            }
        } else {
            ctx.loggingPort.debug(
                FirestoreSyncContext.TAG,
                "DefaultModel ${effectiveEntity.modelType.name} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    private suspend fun upsertLegacyThinking(
        entity: DefaultModelEntity,
        doc: DocumentSnapshot,
    ): UpsertLocalOutcome {
        val target =
            DefaultModelAssignment(
                modelType = entity.modelType,
                localConfigId = entity.localConfigId,
                apiConfigId = entity.apiConfigId,
                ttsProviderId = entity.ttsProviderId,
                mediaProviderId = entity.mediaProviderId,
                liveVoiceProviderId = entity.liveVoiceProviderId,
                source = entity.source,
                providedModelId = entity.providedModelId,
            ).target
        val capture = ctx.legacyThinkingCapture
        if (capture == null) {
            ctx.loggingPort.warning(
                FirestoreSyncContext.TAG,
                "Skipping legacy THINKING capture for ${doc.id}: capture use case not wired",
            )
        } else if (target != null && !capture(target)) {
            ctx.loggingPort.warning(
                FirestoreSyncContext.TAG,
                "Skipping legacy THINKING capture for ${doc.id}: capture rejected the target id",
            )
        }
        // Guard: never let an older incoming THINKING document overwrite
        // a newer live local row (capture above already ran on the
        // incoming ids). Mirrors the normal path: log and report Applied.
        val existing = ctx.daos.defaultModelsDao.getDefault(entity.modelType)
        if (existing != null && existing.updatedAt >= entity.updatedAt) {
            ctx.loggingPort.debug(
                FirestoreSyncContext.TAG,
                "DefaultModel ${entity.modelType.name} local is newer or same age, skipping remote update",
            )
            return UpsertLocalOutcome.Applied
        }
        // Already-deleted incoming: converge in place (pending_sync=0,
        // incoming updated_at preserved) so re-pulls never re-pend it.
        // Live incoming: we initiate the deletion (pending_sync=1, now).
        val tombstone =
            if (entity.deleted) {
                entity.copy(deleted = true, pendingSync = 0)
            } else {
                entity.copy(
                    deleted = true,
                    pendingSync = 1,
                    updatedAt = System.currentTimeMillis(),
                )
            }
        ctx.daos.defaultModelsDao.upsert(tombstone)
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        // ENC-659: unknown future document ids are tolerated (skip with a
        // log) instead of throwing on valueOf. Delete events target the
        // document's own row, so a legacy FAST delete soft-deletes the
        // FAST row only, never DEFAULT (B-1).
        val modelType =
            resolveDefaultModelType(id, deleted = true) ?: run {
                ctx.loggingPort.warning(
                    FirestoreSyncContext.TAG,
                    "Skipping DefaultModel delete for unknown document id $id",
                )
                return
            }
        ctx.daos.defaultModelsDao.softDeleteById(modelType)
    }
}

@Suppress("DEPRECATION")
private fun resolveDefaultModelType(
    docId: String,
    deleted: Boolean = false,
): ModelType? =
    when (docId) {
        // ENC-659: legacy live FAST documents land on the DEFAULT row.
        // A deleted FAST document targets the FAST row only (B-1), so
        // it can never soft-delete the DEFAULT assignment.
        ModelType.FAST.name -> if (deleted) ModelType.FAST else ModelType.DEFAULT
        else -> ModelType.entries.firstOrNull { it.name == docId }
    }
