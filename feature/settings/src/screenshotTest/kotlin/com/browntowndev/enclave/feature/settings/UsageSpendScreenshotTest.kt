package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.settings.usage.UsageSpendSheetContent

/**
 * ENC-1155 goldens for the usage & spend sheet's Provided pool section.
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

@PreviewTest
@Preview(name = "UsageSpendProvidedSuccess Tonal Light", showBackground = true)
@Composable
fun UsageSpendProvidedSuccessTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { UsageSpendProvidedSuccessSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedSuccess Tonal Dark", showBackground = true)
@Composable
fun UsageSpendProvidedSuccessTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { UsageSpendProvidedSuccessSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedSuccess Neo Light", showBackground = true)
@Composable
fun UsageSpendProvidedSuccessNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { UsageSpendProvidedSuccessSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedSuccess Neo Dark", showBackground = true)
@Composable
fun UsageSpendProvidedSuccessNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { UsageSpendProvidedSuccessSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedError Tonal Light", showBackground = true)
@Composable
fun UsageSpendProvidedErrorTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { UsageSpendProvidedErrorSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedError Tonal Dark", showBackground = true)
@Composable
fun UsageSpendProvidedErrorTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { UsageSpendProvidedErrorSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedError Neo Light", showBackground = true)
@Composable
fun UsageSpendProvidedErrorNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { UsageSpendProvidedErrorSample() }
}

@PreviewTest
@Preview(name = "UsageSpendProvidedError Neo Dark", showBackground = true)
@Composable
fun UsageSpendProvidedErrorNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { UsageSpendProvidedErrorSample() }
}

@PreviewTest
@Preview(name = "UsageSpendLocalOnly Tonal Light", showBackground = true)
@Composable
fun UsageSpendLocalOnlyTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { UsageSpendLocalOnlySample() }
}

@PreviewTest
@Preview(name = "UsageSpendLocalOnly Tonal Dark", showBackground = true)
@Composable
fun UsageSpendLocalOnlyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { UsageSpendLocalOnlySample() }
}

@PreviewTest
@Preview(name = "UsageSpendLocalOnly Neo Light", showBackground = true)
@Composable
fun UsageSpendLocalOnlyNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { UsageSpendLocalOnlySample() }
}

@PreviewTest
@Preview(name = "UsageSpendLocalOnly Neo Dark", showBackground = true)
@Composable
fun UsageSpendLocalOnlyNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { UsageSpendLocalOnlySample() }
}
