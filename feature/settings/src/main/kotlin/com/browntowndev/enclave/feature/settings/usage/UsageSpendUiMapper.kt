package com.browntowndev.enclave.feature.settings.usage

import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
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
import java.time.format.FormatStyle
import java.util.Locale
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
                    // ENC-578: the meter counts settled plus reserved
                    // (held) amounts against the server allowance. The
                    // rows below stay settled-only, so a held amount
                    // never reads as spend. In-flight streams count
                    // only once the server settles them.
                    val meterUsedMicroUsd = usage.usedMicroUsd + usage.reservedMicroUsd
                    val meterFillFraction =
                        if (usage.allowanceMicroUsd > 0) {
                            (meterUsedMicroUsd.toFloat() / usage.allowanceMicroUsd.toFloat())
                                .coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                    val meterState =
                        when {
                            usage.allowanceMicroUsd > 0 && meterUsedMicroUsd >= usage.allowanceMicroUsd ->
                                ProvidedUsageMeterStateUi.EXHAUSTED

                            meterFillFraction >= NEAR_CAP_FRACTION -> ProvidedUsageMeterStateUi.NEAR_CAP
                            else -> ProvidedUsageMeterStateUi.NORMAL
                        }
                    val periodDateLabel = formatPeriodDate(usage.periodEndMillis)
                    // Sean's Dec 24 ruling (ENC-578): freeAccess resets
                    // on its calendar month end; Stripe plans renew on
                    // their billing period end. Both dates are the
                    // server periodEndMillis; only the plan key is compared.
                    val isCalendarMonthPlan = usage.planKey == FREE_ACCESS_PLAN_KEY
                    val periodLabel =
                        if (isCalendarMonthPlan) {
                            "Resets $periodDateLabel"
                        } else {
                            "Renews $periodDateLabel"
                        }
                    val meterStatusLabel =
                        when (meterState) {
                            ProvidedUsageMeterStateUi.NORMAL -> null
                            ProvidedUsageMeterStateUi.NEAR_CAP -> "You're near this period's limit."
                            ProvidedUsageMeterStateUi.EXHAUSTED ->
                                "Monthly inference allowance exhausted. " +
                                    "Provided models and new cloud sessions pause until $periodDateLabel."
                        }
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
                        meterFillFraction = meterFillFraction,
                        meterHeadlineLabel =
                            "${formatMicroUsd(meterUsedMicroUsd)} of " +
                                "${formatMicroUsd(usage.allowanceMicroUsd)} this period",
                        periodLabel = periodLabel,
                        meterStatusLabel = meterStatusLabel,
                        meterState = meterState,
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

        private fun formatPeriodDate(periodEndMillis: Long): String {
            // UTC matches how the server builds period ends, so the
            // calendar reset date does not shift a day early locally.
            val date =
                Instant
                    .ofEpochMilli(periodEndMillis)
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()
            return DateTimeFormatter
                .ofLocalizedDate(FormatStyle.MEDIUM)
                .withLocale(Locale.US)
                .format(date)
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

            // Mirrors FREE_ACCESS_PLAN_KEY in functions plans.ts. The
            // allowance itself always comes from the server summary.
            private const val FREE_ACCESS_PLAN_KEY = "freeAccess"

            // ENC-512 names 80% as the near-cap example; plans.ts
            // carries no threshold, so the presentation threshold
            // lives here with the meter math.
            private const val NEAR_CAP_FRACTION = 0.8f
        }
    }
