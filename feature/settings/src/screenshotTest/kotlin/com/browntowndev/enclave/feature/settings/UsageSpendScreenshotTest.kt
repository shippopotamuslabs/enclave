package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.settings.usage.UsageSpendSheetContent

/**
 * ENC-1155 goldens for the usage & spend sheet's Enclave Cloud pool section.
 *
 * Sheet samples are staged via the shared `EnclaveStagedSheet` harness
 * around the production `UsageSpendSheetContent` body (not a live
 * `EnclaveModalBottomSheet`: live-sheet goldens record blank before the
 * enter animation settles, ENC-443), with the same `EnclaveSheetHeader`
 * the production `EnclaveTelemetryStatsSheet` wrapper renders. Sample
 * values mirror `SettingsUsageSpendScreenTest`.
 */
@Composable
private fun UsageSpendProvidedSuccessSample() {
    EnclaveStagedSheet {
        EnclaveSheetHeader(
            title = "Usage & spend",
            subtitle = "API inference costs across providers",
            onDismiss = {},
        )
        UsageSpendSheetContent(
            state =
                UsageSpendSheetUiState(
                    isVisible = true,
                    selectedPeriod = UsagePeriodUi.CURRENT_MONTH,
                    totalCostLabel = "$0.006700",
                    providerRows =
                        listOf(
                            UsageSpendProviderRowUi("OpenAI", "$0.002500", 1),
                            UsageSpendProviderRowUi("Anthropic", "$0.003000", 1),
                        ),
                    providedUsage =
                        ProvidedUsageSectionUi.Success(
                            planLabel = "freeAccess",
                            allowanceLabel = "$50",
                            usedLabel = "$15.75",
                            remainingLabel = "$33.5",
                            tokensLabel = "$12.5",
                            computeLabel = "$3.25",
                            reservedLabel = "$0.75",
                            meterFillFraction = 0.33f,
                            meterHeadlineLabel = "$16.5 of $50 this period",
                            periodLabel = "Resets Jan 1, 2027",
                            meterStatusLabel = null,
                            meterState = ProvidedUsageMeterStateUi.NORMAL,
                        ),
                ),
        )
    }
}

@Composable
private fun UsageSpendProvidedErrorSample() {
    EnclaveStagedSheet {
        EnclaveSheetHeader(
            title = "Usage & spend",
            subtitle = "API inference costs across providers",
            onDismiss = {},
        )
        UsageSpendSheetContent(
            state =
                UsageSpendSheetUiState(
                    isVisible = true,
                    selectedPeriod = UsagePeriodUi.CURRENT_MONTH,
                    totalCostLabel = "$0.006700",
                    providedUsage =
                        ProvidedUsageSectionUi.Error(message = "Usage unavailable right now"),
                ),
        )
    }
}

@Composable
private fun UsageSpendLocalOnlySample() {
    EnclaveStagedSheet {
        EnclaveSheetHeader(
            title = "Usage & spend",
            subtitle = "API inference costs across providers",
            onDismiss = {},
        )
        UsageSpendSheetContent(
            state =
                UsageSpendSheetUiState(
                    isVisible = true,
                    selectedPeriod = UsagePeriodUi.LIFETIME,
                    totalCostLabel = "$0.006700",
                    providerRows =
                        listOf(
                            UsageSpendProviderRowUi("OpenAI", "$0.002500", 1),
                            UsageSpendProviderRowUi("Anthropic", "$0.003000", 1),
                        ),
                    providedUsage = ProvidedUsageSectionUi.Hidden,
                ),
        )
    }
}

private fun providedSuccessUi(
    planLabel: String = "freeAccess",
    allowanceLabel: String = "$50",
    usedLabel: String = "$15.75",
    remainingLabel: String = "$33.5",
    tokensLabel: String = "$12.5",
    computeLabel: String = "$3.25",
    reservedLabel: String? = "$0.75",
    meterFillFraction: Float = 0.33f,
    meterHeadlineLabel: String = "$16.5 of $50 this period",
    periodLabel: String? = "Resets Jan 1, 2027",
    meterStatusLabel: String? = null,
    meterState: ProvidedUsageMeterStateUi = ProvidedUsageMeterStateUi.NORMAL,
) = ProvidedUsageSectionUi.Success(
    planLabel = planLabel,
    allowanceLabel = allowanceLabel,
    usedLabel = usedLabel,
    remainingLabel = remainingLabel,
    tokensLabel = tokensLabel,
    computeLabel = computeLabel,
    reservedLabel = reservedLabel,
    meterFillFraction = meterFillFraction,
    meterHeadlineLabel = meterHeadlineLabel,
    periodLabel = periodLabel,
    meterStatusLabel = meterStatusLabel,
    meterState = meterState,
)

@Composable
private fun UsageSpendProvidedSample(
    selectedPeriod: UsagePeriodUi,
    providedUsage: ProvidedUsageSectionUi,
) {
    EnclaveStagedSheet {
        EnclaveSheetHeader(
            title = "Usage & spend",
            subtitle = "API inference costs across providers",
            onDismiss = {},
        )
        UsageSpendSheetContent(
            state =
                UsageSpendSheetUiState(
                    isVisible = true,
                    selectedPeriod = selectedPeriod,
                    totalCostLabel = "$0.006700",
                    providerRows =
                        listOf(
                            UsageSpendProviderRowUi("OpenAI", "$0.002500", 1),
                            UsageSpendProviderRowUi("Anthropic", "$0.003000", 1),
                        ),
                    providedUsage = providedUsage,
                ),
        )
    }
}

@Composable
private fun UsageSpendLifetimeProvidedSample() =
    UsageSpendProvidedSample(UsagePeriodUi.LIFETIME, providedSuccessUi())

@Composable
private fun UsageSpendProvidedNearCapSample() =
    UsageSpendProvidedSample(
        UsagePeriodUi.CURRENT_MONTH,
        providedSuccessUi(
            planLabel = "standard",
            allowanceLabel = "$20",
            usedLabel = "$16.5",
            remainingLabel = "$3",
            tokensLabel = "$14",
            computeLabel = "$2.5",
            reservedLabel = "$0.5",
            meterFillFraction = 0.85f,
            meterHeadlineLabel = "$17 of $20 this period",
            periodLabel = "Renews Jan 15, 2027",
            meterStatusLabel = "You're near this period's limit.",
            meterState = ProvidedUsageMeterStateUi.NEAR_CAP,
        ),
    )

@Composable
private fun UsageSpendProvidedExhaustedSample() =
    UsageSpendProvidedSample(
        UsagePeriodUi.CURRENT_MONTH,
        providedSuccessUi(
            usedLabel = "$49.25",
            remainingLabel = "$0",
            tokensLabel = "$40",
            computeLabel = "$9.25",
            meterFillFraction = 1f,
            meterHeadlineLabel = "$50 of $50 this period",
            meterStatusLabel =
                "Monthly inference allowance exhausted. " +
                    "Provided models and new cloud sessions pause until Jan 1, 2027.",
            meterState = ProvidedUsageMeterStateUi.EXHAUSTED,
        ),
    )

@PreviewTest
@Preview(name = "UsageSpendProvidedSuccess Tonal Light", showBackground = true)
@Composable
fun UsageSpendProvidedSuccessTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { UsageSpendProvidedSuccessSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedSuccess Tonal Dark", showBackground = true)
@Composable
fun UsageSpendProvidedSuccessTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { UsageSpendProvidedSuccessSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedError Tonal Light", showBackground = true)
@Composable
fun UsageSpendProvidedErrorTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { UsageSpendProvidedErrorSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedError Tonal Dark", showBackground = true)
@Composable
fun UsageSpendProvidedErrorTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { UsageSpendProvidedErrorSample() }
}

@PreviewTest
@Preview(name = "UsageSpendLocalOnly Tonal Light", showBackground = true)
@Composable
fun UsageSpendLocalOnlyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { UsageSpendLocalOnlySample() }
}

@PreviewTest
@Preview(name = "UsageSpendLocalOnly Tonal Dark", showBackground = true)
@Composable
fun UsageSpendLocalOnlyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { UsageSpendLocalOnlySample() }
}

@PreviewTest
@Preview(name = "UsageSpendLifetimeProvided Tonal Light", showBackground = true)
@Composable
fun UsageSpendLifetimeProvidedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { UsageSpendLifetimeProvidedSample() }
}

@PreviewTest
@Preview(name = "UsageSpendLifetimeProvided Tonal Dark", showBackground = true)
@Composable
fun UsageSpendLifetimeProvidedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { UsageSpendLifetimeProvidedSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedNearCap Tonal Light", showBackground = true)
@Composable
fun UsageSpendProvidedNearCapTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { UsageSpendProvidedNearCapSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedNearCap Tonal Dark", showBackground = true)
@Composable
fun UsageSpendProvidedNearCapTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { UsageSpendProvidedNearCapSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedExhausted Tonal Light", showBackground = true)
@Composable
fun UsageSpendProvidedExhaustedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { UsageSpendProvidedExhaustedSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedExhausted Tonal Dark", showBackground = true)
@Composable
fun UsageSpendProvidedExhaustedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { UsageSpendProvidedExhaustedSample() }
}

