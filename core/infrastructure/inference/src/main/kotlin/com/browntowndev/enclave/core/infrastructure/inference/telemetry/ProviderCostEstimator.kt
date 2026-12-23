package com.browntowndev.enclave.core.infrastructure.inference.telemetry

import com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing
import com.browntowndev.enclave.domain.model.telemetry.TelemetryCostSource
import com.browntowndev.enclave.domain.model.telemetry.TelemetryCostStatus
import java.math.BigDecimal
import javax.inject.Inject

data class CostEstimate(
    val costUsd: BigDecimal?,
    val costStatus: TelemetryCostStatus,
    val costSource: TelemetryCostSource,
)

/** Token counts billed for one provider turn (ENC-936: grouped from cost-estimator parameter lists). */
internal data class TokenCounts(
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val reasoningTokens: Int? = null,
    val cacheReadInputTokens: Int? = null,
    val cacheCreationInputTokens: Int? = null,
)

class ProviderCostEstimator
    @Inject
    constructor(
        private val savedPricingEstimator: SavedApiModelPricingEstimator,
    ) {
        internal fun estimateAnthropic(
            tokens: TokenCounts,
            savedPricing: ApiModelSavedPricing? = null,
        ): CostEstimate =
            estimateFromSaved(
                savedPricing = savedPricing,
                tokens = tokens,
                inputTokensExcludeCacheReads = true,
            )

        fun estimateOpenAiCompatible(
            inputTokens: Int?,
            outputTokens: Int?,
            reasoningTokens: Int?,
            cacheReadInputTokens: Int?,
            savedPricing: ApiModelSavedPricing? = null,
        ): CostEstimate =
            estimateFromSaved(
                savedPricing = savedPricing,
                tokens =
                    TokenCounts(
                        inputTokens = inputTokens,
                        outputTokens = outputTokens,
                        reasoningTokens = reasoningTokens,
                        cacheReadInputTokens = cacheReadInputTokens,
                    ),
            )

        private fun estimateFromSaved(
            savedPricing: ApiModelSavedPricing?,
            tokens: TokenCounts,
            inputTokensExcludeCacheReads: Boolean = false,
        ): CostEstimate {
            val pricing = savedPricing?.takeIf { it.hasPromptAndCompletionRates() } ?: return unavailable()
            val cost =
                savedPricingEstimator.estimateCostUsd(
                    pricing = pricing,
                    tokens = tokens,
                    inputTokensExcludeCacheReads = inputTokensExcludeCacheReads,
                )
            return if (cost == null) {
                unavailable()
            } else {
                CostEstimate(
                    costUsd = cost,
                    costStatus = TelemetryCostStatus.ESTIMATED,
                    costSource = TelemetryCostSource.SAVED_MODEL_PRICING,
                )
            }
        }

        private fun unavailable(): CostEstimate =
            CostEstimate(
                costUsd = null,
                costStatus = TelemetryCostStatus.UNAVAILABLE,
                costSource = TelemetryCostSource.NOT_AVAILABLE,
            )
    }
