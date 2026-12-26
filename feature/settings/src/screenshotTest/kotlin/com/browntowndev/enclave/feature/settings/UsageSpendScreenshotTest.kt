package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsage
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import com.browntowndev.enclave.domain.model.telemetry.ProviderUsageSpendRow
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import com.browntowndev.enclave.feature.settings.usage.UsageSpendSheetContent
import com.browntowndev.enclave.feature.settings.usage.UsageSpendUiMapper
import java.math.BigDecimal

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
private val periodEnd2026 = 1_767_225_600_000L
private fun mappedState(tokens: Long, compute: Long, reserved: Long, providers: List<ProviderUsageSpendRow>) =
    UsageSpendUiMapper().mapUsageSpend(
        UsageSpendSummary(UsagePeriod.CURRENT_MONTH, null, null, BigDecimal("0.006700"), if (providers.isEmpty()) 0 else 2, 0, providers),
        isVisible = true,
        providedResult = ProvidedMonthlyUsageResult.Success(ProvidedMonthlyUsage("m_2026-01", "standard", 50_000_000, tokens, compute, reserved, 0, periodEnd2026)),
    )

@Composable
private fun MappedSample(state: UsageSpendSheetUiState) {
    EnclaveStagedSheet {
        EnclaveSheetHeader(title = "Usage & spend", subtitle = "API inference costs across providers", onDismiss = {})
        UsageSpendSheetContent(state = state)
    }
}

private val defaultProviders = listOf(
    ProviderUsageSpendRow("OpenAI", BigDecimal("0.002500"), 640, 1284, 2_100_000),
    ProviderUsageSpendRow("Anthropic", BigDecimal("0.003000"), 320, 640, 1_050_000),
)

@Composable
private fun UsageSpendProvidedSuccessSample() =
    MappedSample(mappedState(9_100_000, 3_300_000, 3_000_000, defaultProviders))
@Composable
private fun UsageSpendByokPopulatedSample() =
    MappedSample(
        mappedState(
            9_100_000, 3_300_000, 3_000_000,
            listOf(ProviderUsageSpendRow("OpenAI", BigDecimal("0.042100"), 1284, 1284, 2_100_000)),
        ),
    )
@Composable
private fun UsageSpendByokEmptySample() =
    MappedSample(mappedState(9_100_000, 3_300_000, 0, emptyList()))

// The Error golden carries no provider rows, as before.
@Composable
private fun UsageSpendProvidedErrorSample() =
    UsageSpendProvidedSample(
        UsagePeriodUi.CURRENT_MONTH,
        ProvidedUsageSectionUi.Error(message = "Usage unavailable right now"),
        providerRows = emptyList(),
    )

@Composable
private fun UsageSpendLocalOnlySample() =
    UsageSpendProvidedSample(UsagePeriodUi.LIFETIME, ProvidedUsageSectionUi.Hidden)

private fun providedSuccessUi(
    planLabel: String = "freeAccess",
    allowanceLabel: String = "$50",
    usedLabel: String = "$15.75",
    remainingLabel: String = "$33.5",
    tokensLabel: String = "$12.5",
    computeLabel: String = "$3.25",
    reservedLabel: String? = "$0.75",
    meter: ProvidedUsageSectionUi.ProvidedUsageMeterUi? = null,
) = ProvidedUsageSectionUi.Success(
    planLabel = planLabel,
    allowanceLabel = allowanceLabel,
    usedLabel = usedLabel,
    remainingLabel = remainingLabel,
    tokensLabel = tokensLabel,
    computeLabel = computeLabel,
    reservedLabel = reservedLabel,
    meter = meter,
)

@Composable
private fun UsageSpendProvidedSample(
    selectedPeriod: UsagePeriodUi,
    providedUsage: ProvidedUsageSectionUi,
    providerRows: List<UsageSpendProviderRowUi> =
        listOf(
            UsageSpendProviderRowUi("OpenAI", "$0.002500", 1),
            UsageSpendProviderRowUi("Anthropic", "$0.003000", 1),
        ),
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
                    providerRows = providerRows,
                    providedUsage = providedUsage,
                ),
        )
    }
}

// Lifetime carries no meter, mirroring the mapper contract.
@Composable
private fun UsageSpendLifetimeProvidedSample() =
    UsageSpendProvidedSample(UsagePeriodUi.LIFETIME, providedSuccessUi(meter = null))

@Composable
private fun UsageSpendProvidedNearCapSample() =
    MappedSample(mappedState(33_900_000, 7_300_000, 3_000_000, emptyList()))

@Composable
private fun UsageSpendProvidedExhaustedSample() =
    MappedSample(mappedState(41_600_000, 8_400_000, 3_000_000, emptyList()))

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


@PreviewTest
@Preview(name = "UsageSpendByokPopulated Tonal Light", showBackground = true)
@Composable
fun UsageSpendByokPopulatedTonalLightPreview() { EnclaveTheme(darkTheme = false) { UsageSpendByokPopulatedSample() } }

@PreviewTest
@Preview(name = "UsageSpendByokPopulated Tonal Dark", showBackground = true)
@Composable
fun UsageSpendByokPopulatedTonalDarkPreview() { EnclaveTheme(darkTheme = true) { UsageSpendByokPopulatedSample() } }

@PreviewTest
@Preview(name = "UsageSpendByokEmpty Tonal Light", showBackground = true)
@Composable
fun UsageSpendByokEmptyTonalLightPreview() { EnclaveTheme(darkTheme = false) { UsageSpendByokEmptySample() } }

@PreviewTest
@Preview(name = "UsageSpendByokEmpty Tonal Dark", showBackground = true)
@Composable
fun UsageSpendByokEmptyTonalDarkPreview() { EnclaveTheme(darkTheme = true) { UsageSpendByokEmptySample() } }
