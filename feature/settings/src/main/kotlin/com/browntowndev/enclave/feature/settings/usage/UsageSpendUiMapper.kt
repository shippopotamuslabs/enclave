package com.browntowndev.enclave.feature.settings.usage

import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsage
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySourceKind
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import com.browntowndev.enclave.feature.settings.ProvidedUsageMeterStateUi
import com.browntowndev.enclave.feature.settings.ProvidedUsageSectionUi
import com.browntowndev.enclave.feature.settings.UsageSpendProviderRowUi
import com.browntowndev.enclave.feature.settings.UsageSpendSheetUiState
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

class UsageSpendUiMapper
    @Inject
    constructor() {
        fun mapProvidedUsage(
            result: ProvidedMonthlyUsageResult?,
            isVisible: Boolean,
            period: UsagePeriod,
        ): ProvidedUsageSectionUi =
            when (result) {
                null -> if (isVisible) ProvidedUsageSectionUi.Loading else ProvidedUsageSectionUi.Hidden
                is ProvidedMonthlyUsageResult.Success -> successSection(usage = result.usage, period = period)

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

        private fun successSection(
            usage: ProvidedMonthlyUsage,
            period: UsagePeriod,
        ): ProvidedUsageSectionUi.Success {
            // ENC-578: the meter counts settled plus reserved (held)
            // amounts against the server allowance; the rows below
            // stay settled-only. The meter exists only for the
            // current month; Lifetime keeps the totals rows alone.
            val meterUsedMicroUsd = usage.usedMicroUsd + usage.reservedMicroUsd
            val meterFillFraction = cappedRatio(meterUsedMicroUsd, usage.allowanceMicroUsd).toFloat()
            val meterState =
                when {
                    usage.allowanceMicroUsd > 0 && meterUsedMicroUsd >= usage.allowanceMicroUsd ->
                        ProvidedUsageMeterStateUi.EXHAUSTED

                    usage.allowanceMicroUsd <= 0 && meterUsedMicroUsd > 0 ->
                        ProvidedUsageMeterStateUi.EXHAUSTED

                    meterFillFraction >= NEAR_CAP_FRACTION -> ProvidedUsageMeterStateUi.NEAR_CAP
                    else -> ProvidedUsageMeterStateUi.NORMAL
                }
            val meter = if (period == UsagePeriod.CURRENT_MONTH) meterUi(usage, meterState, meterFillFraction) else null
            return ProvidedUsageSectionUi.Success(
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
                meter = meter,
            )
        }

        private fun meterUi(
            usage: ProvidedMonthlyUsage,
            meterState: ProvidedUsageMeterStateUi,
            totalFraction: Float,
        ): ProvidedUsageSectionUi.ProvidedUsageMeterUi {
            // UTC matches how the server builds period ends, so the reset date does not shift a day early locally.
            val date = Instant.ofEpochMilli(usage.periodEndMillis).atZone(ZoneOffset.UTC).toLocalDate()
            val shortDate = DateTimeFormatter.ofPattern("MMM d", Locale.US).format(date)
            val cap = usage.allowanceMicroUsd
            val settledRatio = cappedRatio(usage.usedMicroUsd, cap)
            val percent = kotlin.math.round(settledRatio * 100.0).toInt()
            return ProvidedUsageSectionUi.ProvidedUsageMeterUi(
                settledFraction = settledRatio.toFloat(),
                totalFraction = totalFraction,
                headlineLabel = "${formatMicroUsd(usage.usedMicroUsd, fixedTwoDecimals = true)} used of ${formatMicroUsd(cap)}",
                percentLabel = "$percent%",
                chipLabel = "${usage.planKey.replaceFirstChar { it.uppercaseChar() }} · ${formatMicroUsd(cap)}",
                legendLabel = if (usage.reservedMicroUsd > 0) {
                    "Includes ${formatMicroUsd(usage.reservedMicroUsd, fixedTwoDecimals = true)} held by a running session"
                } else null,
                resetLabel = "Resets $shortDate",
                statusLabel = when (meterState) {
                    ProvidedUsageMeterStateUi.NORMAL -> null
                    ProvidedUsageMeterStateUi.NEAR_CAP -> "Near your limit for this period."
                    ProvidedUsageMeterStateUi.EXHAUSTED ->
                        "Included usage is used up. New cloud chats and coding sessions pause until $shortDate. Your own keys still work."
                },
                tokensLabel = formatMicroUsd(usage.settledTokensMicroUsd, fixedTwoDecimals = true),
                computeLabel = formatMicroUsd(usage.settledComputeMicroUsd, fixedTwoDecimals = true),
                state = meterState,
            )
        }

        private fun cappedRatio(numerator: Long, cap: Long): Double =
            if (cap > 0) {
                (numerator.toDouble() / cap.toDouble()).coerceIn(0.0, 1.0)
            } else if (numerator > 0) {
                1.0
            } else {
                0.0
            }

        fun mapUsageSpend(
            summary: UsageSpendSummary,
            isVisible: Boolean,
            providedResult: ProvidedMonthlyUsageResult? = null,
        ): UsageSpendSheetUiState {
            val hasProviders = summary.providerBreakdown.isNotEmpty()
            val mappedRows =
                summary.providerBreakdown.map { row ->
                    row to
                        UsageSpendProviderRowUi(
                            providerLabel = row.providerLabel,
                            costLabel = formatProviderCost(row.totalCostUsd),
                            turnCount = row.turnCount,
                            activityLabel = formatActivity(row),
                            secondaryLabel = turnsLabel(row.turnCount),
                        )
                }
            return UsageSpendSheetUiState(
                isVisible = isVisible,
                selectedPeriod = summary.period.toUi(),
                totalCostLabel = "$" + summary.totalCostUsd.setScale(6, RoundingMode.HALF_UP).toPlainString(),
                providerRows = mappedRows.map { it.second },
                yourKeysRows =
                    mappedRows
                        .filter { it.first.sourceKind != TelemetrySourceKind.LOCAL }
                        .map { it.second },
                emptyMessage = if (!hasProviders && summary.telemetryBackedTurnCount == 0) "No usage recorded" else null,
                missingCostTurnsLabel =
                    if (summary.missingCostTurnCount > 0) {
                        summary.missingCostTurnCount.toString()
                    } else {
                        null
                    },
                providedUsage =
                    mapProvidedUsage(
                        result = providedResult,
                        isVisible = isVisible,
                        period = summary.period,
                    ),
            )
        }

        private fun UsagePeriod.toUi() =
            when (this) {
                UsagePeriod.LIFETIME -> com.browntowndev.enclave.feature.settings.UsagePeriodUi.LIFETIME
                UsagePeriod.CURRENT_MONTH -> com.browntowndev.enclave.feature.settings.UsagePeriodUi.CURRENT_MONTH
            }

        private fun turnsLabel(turnCount: Int): String = "$turnCount turn${if (turnCount == 1) "" else "s"}"

        private fun formatActivity(row: com.browntowndev.enclave.domain.model.telemetry.ProviderUsageSpendRow): String {
            if (row.totalTokens == 0) {
                return "${formatProviderCost(row.totalCostUsd)} · ${turnsLabel(row.turnCount)}"
            }
            val req = java.text.NumberFormat.getIntegerInstance(Locale.US).format(row.requestCount)
            val tokens = row.totalTokens
            var divisor = BigDecimal.ONE
            var suffix = ""
            if (tokens >= TOKENS_M) {
                divisor = BigDecimal(TOKENS_M)
                suffix = "M"
            } else if (tokens >= TOKENS_K) {
                divisor = BigDecimal(TOKENS_K)
                suffix = "K"
            }
            var compact = BigDecimal(tokens).divide(divisor, 1, RoundingMode.HALF_UP)
            if (suffix == "K" && compact >= BigDecimal(TOKENS_K)) {
                compact = BigDecimal(tokens).divide(BigDecimal(TOKENS_M), 1, RoundingMode.HALF_UP)
                suffix = "M"
            }
            return "$req req · ${compact.stripTrailingZeros().toPlainString()}$suffix tok"
        }

        private fun formatMicroUsd(microUsd: Long, fixedTwoDecimals: Boolean = false): String {
            val scaled = BigDecimal(microUsd).movePointLeft(6)
            val usd = if (fixedTwoDecimals) scaled.setScale(2, RoundingMode.HALF_UP) else scaled.stripTrailingZeros()
            return "$" + usd.toPlainString()
        }

        private fun formatProviderCost(value: BigDecimal?): String =
            if (value == null) {
                UNKNOWN
            } else {
                "$" + value.setScale(6, RoundingMode.HALF_UP).toPlainString()
            }

        companion object {
            private const val UNKNOWN = "Unknown"

            // ENC-512 names 80% as the near-cap example; plans.ts
            // carries no threshold, so the presentation threshold
            // lives here with the meter math.
            private const val NEAR_CAP_FRACTION = 0.8f
            private const val TOKENS_K = 1_000
            private const val TOKENS_M = 1_000_000
        }
    }
