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

internal class ApiModelConfigSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<ApiModelConfigurationEntity> {
    private val delegate = ApiModelConfigSyncHandlerDelegate(ctx)

    override suspend fun repairForSync(entity: ApiModelConfigurationEntity): ApiModelConfigurationEntity {
        val repaired = SensitiveEntityFieldEncryptors.encrypt(entity, ctx.sensitiveSelfHealer)
        if (repaired == entity) return entity
        delegate.persistRepaired(repaired)
        return repaired
    }

    override val collectionPath = "api_model_configs"

    override suspend fun claimPending() = ctx.daos.apiModelConfigurationsDao.claimPending()

    override suspend fun getClaimedForSync() = ctx.daos.apiModelConfigurationsDao.getClaimedForSync()

    override suspend fun markSynced(entities: List<ApiModelConfigurationEntity>) =
        ctx.daos.apiModelConfigurationsDao.markSynced(entities.map { it.id })

    override fun getEntityId(entity: ApiModelConfigurationEntity) = entity.id.value

    override suspend fun toFirestore(local: ApiModelConfigurationEntity) =
        mapOf(
            "api_credentials_id" to local.apiCredentialsId.value,
            "display_name" to local.displayName.encryptedForFirestore(ctx, collectionPath, local.id.value, "display_name"),
            "model_id" to local.modelId,
            "is_multimodal" to local.isMultimodal,
            "custom_headers" to
                local.customHeaders.encryptedForFirestore(
                    ctx,
                    collectionPath,
                    local.id.value,
                    "custom_headers",
                ),
            "max_tokens" to local.maxTokens,
            "context_window" to local.contextWindow,
            "temperature" to local.temperature,
            "top_p" to local.topP,
            "top_k" to local.topK,
            "min_p" to local.minP,
            "frequency_penalty" to local.frequencyPenalty,
            "presence_penalty" to local.presencePenalty,
            "system_prompt" to local.systemPrompt.encryptedForFirestore(ctx, collectionPath, local.id.value, "system_prompt"),
            "max_tokens_disabled" to local.maxTokensDisabled,
            "temperature_disabled" to local.temperatureDisabled,
            "top_p_disabled" to local.topPDisabled,
            "top_k_disabled" to local.topKDisabled,
            "min_p_disabled" to local.minPDisabled,
            "frequency_penalty_disabled" to local.frequencyPenaltyDisabled,
            "presence_penalty_disabled" to local.presencePenaltyDisabled,
            "reasoning_effort" to local.reasoningEffort,
            "openrouter_provider_sort" to local.openRouterProviderSort,
            "openrouter_allow_fallbacks" to local.openRouterAllowFallbacks,
            "openrouter_require_parameters" to local.openRouterRequireParameters,
            "openrouter_data_collection" to local.openRouterDataCollectionPolicy,
            "openrouter_zdr" to local.openRouterZeroDataRetention,
            "openrouter_preferred_provider" to local.openRouterPreferredProvider,
            "include_reasoning_content_on_request" to local.includeReasoningContentOnRequest,
            "prompt_price_usd_per_million" to local.promptPriceUsdPerMillion,
            "completion_price_usd_per_million" to local.completionPriceUsdPerMillion,
            "cached_prompt_price_usd_per_million" to local.cachedPromptPriceUsdPerMillion,
            "updated_at" to local.updatedAt,
            "deleted" to local.deleted,
        )

    override fun fromFirestore(doc: DocumentSnapshot): ApiModelConfigurationEntity {
        val sampling = delegate.samplingFields(doc)
        val disabled = delegate.disabledFlags(doc)
        val openRouter = delegate.openRouterFields(doc)
        return ApiModelConfigurationEntity(
            id = ApiModelConfigurationId(doc.id),
            apiCredentialsId = ApiCredentialsId(doc.getString("api_credentials_id") ?: ""),
            displayName = doc.getEncryptedField(ctx, "display_name") ?: "",
            modelId = doc.getString("model_id") ?: "",
            isMultimodal = doc.getBoolean("is_multimodal") ?: false,
            customHeaders = doc.getEncryptedField(ctx, "custom_headers") ?: "{}",
            maxTokens = sampling.maxTokens,
            contextWindow = sampling.contextWindow,
            temperature = sampling.temperature,
            topP = sampling.topP,
            topK = sampling.topK,
            minP = sampling.minP,
            frequencyPenalty = sampling.frequencyPenalty,
            presencePenalty = sampling.presencePenalty,
            systemPrompt = doc.getEncryptedField(ctx, "system_prompt") ?: "",
            maxTokensDisabled = disabled.maxTokensDisabled,
            temperatureDisabled = disabled.temperatureDisabled,
            topPDisabled = disabled.topPDisabled,
            topKDisabled = disabled.topKDisabled,
            minPDisabled = disabled.minPDisabled,
            frequencyPenaltyDisabled = disabled.frequencyPenaltyDisabled,
            presencePenaltyDisabled = disabled.presencePenaltyDisabled,
            reasoningEffort = openRouter.reasoningEffort,
            openRouterProviderSort = openRouter.openRouterProviderSort,
            openRouterAllowFallbacks = openRouter.openRouterAllowFallbacks,
            openRouterRequireParameters = openRouter.openRouterRequireParameters,
            openRouterDataCollectionPolicy = openRouter.openRouterDataCollectionPolicy,
            openRouterZeroDataRetention = openRouter.openRouterZeroDataRetention,
            openRouterPreferredProvider = openRouter.openRouterPreferredProvider,
            includeReasoningContentOnRequest = openRouter.includeReasoningContentOnRequest,
            promptPriceUsdPerMillion = openRouter.promptPriceUsdPerMillion,
            completionPriceUsdPerMillion = openRouter.completionPriceUsdPerMillion,
            cachedPromptPriceUsdPerMillion = openRouter.cachedPromptPriceUsdPerMillion,
            updatedAt = doc.getLong("updated_at") ?: 0L,
            deleted = doc.getBoolean("deleted") ?: false,
        )
    }

    override suspend fun upsertLocal(
        entity: ApiModelConfigurationEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        missingParentSkip(
            parentExists = ctx.daos.apiCredentialsDao.getByIdIncludingDeleted(entity.apiCredentialsId) != null,
            entityKind = "ApiModelConfig",
            entityId = entity.id.value,
            parentKind = "ApiCredentials",
            parentId = entity.apiCredentialsId.value,
        )?.let { return it }
        val existing = ctx.daos.apiModelConfigurationsDao.getById(entity.id)
        if (existing == null || entity.updatedAt >= existing.updatedAt) {
            ctx.daos.apiModelConfigurationsDao.upsert(entity.copy(pendingSync = 0))
        } else {
            DebugLog.d(
                FirestoreSyncContext.TAG,
                "ApiModelConfig ${entity.id.value} local is newer or same age, skipping remote update",
            )
        }
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        ctx.daos.apiModelConfigurationsDao.softDeleteById(ApiModelConfigurationId(id))
    }
}
