package com.browntowndev.enclave.feature.settings.usage

import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import com.browntowndev.enclave.feature.settings.ProvidedUsageSectionUi
import com.browntowndev.enclave.feature.settings.UsageSpendProviderRowUi
import com.browntowndev.enclave.feature.settings.UsageSpendSheetUiState
import java.math.BigDecimal
import java.math.RoundingMode
import javax.inject.Inject

class UsageSpendUiMapper
    @Inject
    constructor() {
        fun mapProvidedUsage(
            result: ProvidedMonthlyUsageResult?,
            isVisible: Boolean,
        ): ProvidedUsageSectionUi =
            when (result) {
                null -> if (isVisible) ProvidedUsageSectionUi.Loading else ProvidedUsageSectionUi.Hidden
                is ProvidedMonthlyUsageResult.Success -> {
                    val usage = result.usage
                    ProvidedUsageSectionUi.Success(
                        planLabel = usage.planKey,
                        allowanceLabel = formatMicroUsd(usage.allowanceMicroUsd),
                        usedLabel = formatMicroUsd(usage.usedMicroUsd),
                        remainingLabel = formatMicroUsd(usage.remainingMicroUsd),
                        tokensLabel = formatMicroUsd(usage.settledTokensMicroUsd),
                        computeLabel = formatMicroUsd(usage.settledComputeMicroUsd),
                        reservedLabel =
                            if (usage.reservedMicroUsd > 0) {
                                formatMicroUsd(usage.reservedMicroUsd)
                            } else {
                                null
                            },
                    )
                }

                ProvidedMonthlyUsageResult.SignedOut -> ProvidedUsageSectionUi.Hidden
                ProvidedMonthlyUsageResult.Unauthenticated ->
                    ProvidedUsageSectionUi.Error("Sign-in expired")

                is ProvidedMonthlyUsageResult.EntitlementRequired ->
                    ProvidedUsageSectionUi.Error("Not available for this account")

                ProvidedMonthlyUsageResult.RateLimited ->
                    ProvidedUsageSectionUi.Error("Too many checks, try again later")

                is ProvidedMonthlyUsageResult.Unavailable ->
                    ProvidedUsageSectionUi.Error("Usage unavailable right now")
            }

        fun mapUsageSpend(
            summary: UsageSpendSummary,
            isVisible: Boolean,
            providedResult: ProvidedMonthlyUsageResult? = null,
        ): UsageSpendSheetUiState {
            val hasProviders = summary.providerBreakdown.isNotEmpty()
            return UsageSpendSheetUiState(
                isVisible = isVisible,
                selectedPeriod = summary.period.toUi(),
                totalCostLabel = formatTotal(summary.totalCostUsd),
                providerRows =
                    summary.providerBreakdown.map { row ->
                        UsageSpendProviderRowUi(
                            providerLabel = row.providerLabel,
                            costLabel = formatProviderCost(row.totalCostUsd),
                            turnCount = row.turnCount,
                        )
                    },
                emptyMessage = if (!hasProviders && summary.telemetryBackedTurnCount == 0) "No usage recorded" else null,
                missingCostTurnsLabel =
                    if (summary.missingCostTurnCount > 0) {
                        summary.missingCostTurnCount.toString()
                    } else {
                        null
                    },
                providedUsage = mapProvidedUsage(providedResult, isVisible),
            )
        }

        fun periodLabel(period: UsagePeriod): String =
            when (period) {
                UsagePeriod.LIFETIME -> "Lifetime"
                UsagePeriod.CURRENT_MONTH -> "Current Month"
            }

        private fun UsagePeriod.toUi() =
            when (this) {
                UsagePeriod.LIFETIME -> com.browntowndev.enclave.feature.settings.UsagePeriodUi.LIFETIME
                UsagePeriod.CURRENT_MONTH -> com.browntowndev.enclave.feature.settings.UsagePeriodUi.CURRENT_MONTH
            }

        private fun formatMicroUsd(microUsd: Long): String {
            val usd = BigDecimal(microUsd).movePointLeft(6).stripTrailingZeros()
            return "$" + usd.toPlainString()
        }

        private fun formatTotal(value: BigDecimal): String = "$" + value.setScale(6, RoundingMode.HALF_UP).toPlainString()

        private fun formatProviderCost(value: BigDecimal?): String =
            if (value == null) {
                UNKNOWN
            } else {
                "$" + value.setScale(6, RoundingMode.HALF_UP).toPlainString()
            }

        companion object {
            private const val UNKNOWN = "Unknown"
        }
    }
