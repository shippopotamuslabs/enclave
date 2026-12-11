package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId

@Entity(
    tableName = "api_model_configurations",
    foreignKeys = [
        ForeignKey(
            entity = ApiCredentialsEntity::class,
            parentColumns = ["id"],
            childColumns = ["api_credentials_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["api_credentials_id", "display_name"], unique = true),
    ],
)
data class ApiModelConfigurationEntity(
    @PrimaryKey
    val id: ApiModelConfigurationId,
    @ColumnInfo(name = "api_credentials_id")
    val apiCredentialsId: ApiCredentialsId,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "model_id")
    val modelId: String,
    @ColumnInfo(name = "is_multimodal")
    val isMultimodal: Boolean = false,
    @ColumnInfo(name = "custom_headers")
    val customHeaders: String = "{}",
    @ColumnInfo(name = "max_tokens")
    val maxTokens: Int = 4096,
    @ColumnInfo(name = "context_window")
    val contextWindow: Int = 4096,
    @ColumnInfo(name = "temperature")
    val temperature: Double = 0.7,
    @ColumnInfo(name = "top_p")
    val topP: Double = 0.95,
    @ColumnInfo(name = "top_k")
    val topK: Int? = null,
    @ColumnInfo(name = "min_p")
    val minP: Double = 0.05,
    @ColumnInfo(name = "frequency_penalty")
    val frequencyPenalty: Double = 0.0,
    @ColumnInfo(name = "presence_penalty")
    val presencePenalty: Double = 0.0,
    @ColumnInfo(name = "system_prompt")
    val systemPrompt: String = "",
    @ColumnInfo(name = "max_tokens_disabled")
    val maxTokensDisabled: Boolean = false,
    @ColumnInfo(name = "temperature_disabled")
    val temperatureDisabled: Boolean = false,
    @ColumnInfo(name = "top_p_disabled")
    val topPDisabled: Boolean = false,
    @ColumnInfo(name = "top_k_disabled")
    val topKDisabled: Boolean = false,
    @ColumnInfo(name = "min_p_disabled")
    val minPDisabled: Boolean = false,
    @ColumnInfo(name = "frequency_penalty_disabled")
    val frequencyPenaltyDisabled: Boolean = false,
    @ColumnInfo(name = "presence_penalty_disabled")
    val presencePenaltyDisabled: Boolean = false,
    @ColumnInfo(name = "reasoning_effort")
    val reasoningEffort: String? = null,
    @ColumnInfo(name = "openrouter_provider_sort")
    val openRouterProviderSort: String? = null,
    @ColumnInfo(name = "openrouter_allow_fallbacks")
    val openRouterAllowFallbacks: Boolean? = null,
    @ColumnInfo(name = "openrouter_require_parameters")
    val openRouterRequireParameters: Boolean? = null,
    @ColumnInfo(name = "openrouter_data_collection")
    val openRouterDataCollectionPolicy: String? = null,
    @ColumnInfo(name = "openrouter_zdr")
    val openRouterZeroDataRetention: Boolean? = null,
    @ColumnInfo(name = "openrouter_preferred_provider")
    val openRouterPreferredProvider: String? = null,
    @ColumnInfo(name = "include_reasoning_content_on_request")
    val includeReasoningContentOnRequest: Boolean = false,
    @ColumnInfo(name = "prompt_price_usd_per_million")
    val promptPriceUsdPerMillion: Double? = null,
    @ColumnInfo(name = "completion_price_usd_per_million")
    val completionPriceUsdPerMillion: Double? = null,
    @ColumnInfo(name = "cached_prompt_price_usd_per_million")
    val cachedPromptPriceUsdPerMillion: Double? = null,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "pending_sync")
    val pendingSync: Int = 0,
    @ColumnInfo(name = "deleted")
    val deleted: Boolean = false,
)
