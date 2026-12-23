package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers
import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*
import com.google.firebase.firestore.DocumentSnapshot

internal class ApiModelConfigSyncHandlerDelegate(
    private val ctx: FirestoreSyncContext,
) {
    suspend fun persistRepaired(entity: ApiModelConfigurationEntity) {
        ctx.daos.apiModelConfigurationsDao.upsert(entity)
    }

    internal data class SamplingFields(
        val maxTokens: Int,
        val contextWindow: Int,
        val temperature: Double,
        val topP: Double,
        val topK: Int?,
        val minP: Double,
        val frequencyPenalty: Double,
        val presencePenalty: Double,
    )

    fun samplingFields(doc: DocumentSnapshot) =
        SamplingFields(
            maxTokens = doc.getLong("max_tokens")?.toInt() ?: 4096,
            contextWindow = doc.getLong("context_window")?.toInt() ?: 4096,
            temperature = doc.getDouble("temperature") ?: 0.7,
            topP = doc.getDouble("top_p") ?: 0.95,
            topK = doc.getLong("top_k")?.toInt(),
            minP = doc.getDouble("min_p") ?: 0.05,
            frequencyPenalty = doc.getDouble("frequency_penalty") ?: 0.0,
            presencePenalty = doc.getDouble("presence_penalty") ?: 0.0,
        )

    internal data class DisabledFlags(
        val maxTokensDisabled: Boolean,
        val temperatureDisabled: Boolean,
        val topPDisabled: Boolean,
        val topKDisabled: Boolean,
        val minPDisabled: Boolean,
        val frequencyPenaltyDisabled: Boolean,
        val presencePenaltyDisabled: Boolean,
    )

    fun disabledFlags(doc: DocumentSnapshot) =
        DisabledFlags(
            maxTokensDisabled = doc.getBoolean("max_tokens_disabled") ?: false,
            temperatureDisabled = doc.getBoolean("temperature_disabled") ?: false,
            topPDisabled = doc.getBoolean("top_p_disabled") ?: false,
            topKDisabled = doc.getBoolean("top_k_disabled") ?: false,
            minPDisabled = doc.getBoolean("min_p_disabled") ?: false,
            frequencyPenaltyDisabled = doc.getBoolean("frequency_penalty_disabled") ?: false,
            presencePenaltyDisabled = doc.getBoolean("presence_penalty_disabled") ?: false,
        )

    internal data class OpenRouterFields(
        val reasoningEffort: String?,
        val openRouterProviderSort: String?,
        val openRouterAllowFallbacks: Boolean?,
        val openRouterRequireParameters: Boolean?,
        val openRouterDataCollectionPolicy: String?,
        val openRouterZeroDataRetention: Boolean?,
        val openRouterPreferredProvider: String?,
        val includeReasoningContentOnRequest: Boolean,
        val promptPriceUsdPerMillion: Double?,
        val completionPriceUsdPerMillion: Double?,
        val cachedPromptPriceUsdPerMillion: Double?,
    )

    fun openRouterFields(doc: DocumentSnapshot) =
        OpenRouterFields(
            reasoningEffort = doc.getString("reasoning_effort"),
            openRouterProviderSort = doc.getString("openrouter_provider_sort"),
            openRouterAllowFallbacks = doc.getBoolean("openrouter_allow_fallbacks"),
            openRouterRequireParameters = doc.getBoolean("openrouter_require_parameters"),
            openRouterDataCollectionPolicy = doc.getString("openrouter_data_collection"),
            openRouterZeroDataRetention = doc.getBoolean("openrouter_zdr"),
            openRouterPreferredProvider = doc.getString("openrouter_preferred_provider"),
            includeReasoningContentOnRequest = doc.getBoolean("include_reasoning_content_on_request") ?: false,
            promptPriceUsdPerMillion = doc.getDouble("prompt_price_usd_per_million"),
            completionPriceUsdPerMillion = doc.getDouble("completion_price_usd_per_million"),
            cachedPromptPriceUsdPerMillion = doc.getDouble("cached_prompt_price_usd_per_million"),
        )
}
