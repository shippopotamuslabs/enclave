package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.settings.usage.UsageSpendBottomSheet
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class SettingsUsageSpendScreenTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    // Mirrors the mapper: the meter exists only for the current month.
    private fun providedSuccess(selectedPeriod: UsagePeriodUi) =
        ProvidedUsageSectionUi.Success(
            planLabel = "freeAccess",
            allowanceLabel = "$50",
            usedLabel = "$15.75",
            remainingLabel = "$33.5",
            tokensLabel = "$12.5",
            computeLabel = "$3.25",
            reservedLabel = "$0.75",
            meter =
                if (selectedPeriod == UsagePeriodUi.CURRENT_MONTH) {
                    ProvidedUsageSectionUi.ProvidedUsageMeterUi(
                        settledFraction = 0.315f,
                        totalFraction = 0.33f,
                        headlineLabel = "$15.75 used of $50",
                        percentLabel = "32%",
                        chipLabel = "FreeAccess · $50",
                        legendLabel = "Includes $0.75 held by a running session",
                        resetLabel = "Resets Jan 1",
                        statusLabel = null,
                        tokensLabel = "$12.50",
                        computeLabel = "$3.25",
                        state = ProvidedUsageMeterStateUi.NORMAL,
                    )
                } else {
                    null
                },
        )

    @Test
    fun `TEL_007 settings lifetime view shows provider spend rows`() {
        composeExtension.setContent {
            EnclaveTheme {
                UsageSpendBottomSheet(
                    state =
                        UsageSpendSheetUiState(
                            isVisible = true,
                            selectedPeriod = UsagePeriodUi.LIFETIME,
                            totalCostLabel = "$0.006700",
                            yourKeysRows = emptyList(),
                            providerRows =
                                listOf(
                                    UsageSpendProviderRowUi("OpenAI", "$0.002500", 1, "$0.002500 · 1 turn", "1 turn"),
                                    UsageSpendProviderRowUi("Anthropic", "$0.003000", 1, "$0.003000 · 1 turn", "1 turn"),
                                    UsageSpendProviderRowUi("OpenRouter", "$0.001200", 1, "$0.001200 · 1 turn", "1 turn"),
                                    UsageSpendProviderRowUi("LiteRT", "Unknown", 1, "Unknown · 1 turn", "1 turn"),
                                ),
                        ),
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithTag("usage_spend_period").assertDoesNotExist()
        composeExtension.onNodeWithTag("usage_spend_total").assertDoesNotExist()
        composeExtension.onNodeWithText("Total spend (local estimate)").assertDoesNotExist()
        composeExtension.onNodeWithText("OpenAI").assertExists()
        composeExtension.onNodeWithText("$0.002500").assertExists()
        composeExtension.onNodeWithText("Anthropic").assertExists()
        composeExtension.onNodeWithText("$0.003000").assertExists()
        composeExtension.onNodeWithText("OpenRouter").assertExists()
        composeExtension.onNodeWithText("$0.001200").assertExists()
        composeExtension.onNodeWithText("LiteRT").assertExists()
        composeExtension.onNodeWithText("Unknown").assertExists()
    }

    @Test
    fun `ENC_1155 sheet shows provided pool split without local estimate panel`() {
        composeExtension.setContent {
            EnclaveTheme {
                UsageSpendBottomSheet(
                    state =
                        UsageSpendSheetUiState(
                            isVisible = true,
                            selectedPeriod = UsagePeriodUi.CURRENT_MONTH,
                            totalCostLabel = "$0.006700",
                            yourKeysRows = emptyList(),
                            providedUsage = providedSuccess(UsagePeriodUi.CURRENT_MONTH),
                        ),
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithTag("usage_spend_provided").assertExists()
        composeExtension.onNodeWithTag("usage_spend_provided_meter").assertExists()
        composeExtension.onNodeWithTag("usage_spend_provided_headline").assertExists()
        composeExtension.onNodeWithTag("telemetry_metric_provided_tokens").assertExists()
        composeExtension.onNodeWithTag("telemetry_metric_provided_compute").assertExists()
        composeExtension.onNodeWithTag("usage_spend_provided_percent").assertExists()
        composeExtension.onNodeWithText("Included usage").assertExists()
        composeExtension.onNodeWithText("FreeAccess · $50").assertExists()
        composeExtension.onNodeWithText("$15.75 used of $50").assertExists()
        composeExtension.onNodeWithText("Includes $0.75 held by a running session").assertExists()
        composeExtension.onNodeWithText("Resets Jan 1").assertExists()
        composeExtension.onNodeWithText("No usage on your own keys this period.").assertExists()
        composeExtension.onNodeWithTag("usage_spend_empty").assertDoesNotExist()
        composeExtension.onNodeWithText("No usage recorded").assertDoesNotExist()
        composeExtension.onNodeWithText("Total spend (local estimate)").assertDoesNotExist()
        composeExtension.onNodeWithText("Current Month").assertDoesNotExist()
    }

    @Test
    fun `ENC-578 lifetime tab shows provided totals without meter`() {
        composeExtension.setContent {
            EnclaveTheme {
                UsageSpendBottomSheet(
                    state =
                        UsageSpendSheetUiState(
                            isVisible = true,
                            selectedPeriod = UsagePeriodUi.LIFETIME,
                            totalCostLabel = "$0.006700",
                            yourKeysRows = emptyList(),
                            providedUsage = providedSuccess(UsagePeriodUi.LIFETIME),
                        ),
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithTag("usage_spend_provided").assertExists()
        composeExtension.onNodeWithTag("usage_spend_provided_meter").assertDoesNotExist()
        composeExtension.onNodeWithText("$15.75 used of $50").assertDoesNotExist()
        composeExtension.onNodeWithText("Total spend (local estimate)").assertDoesNotExist()
    }

    @Test
    fun `ENC_1155 sheet without provided usage shows no pool section`() {
        composeExtension.setContent {
            EnclaveTheme {
                UsageSpendBottomSheet(
                    state =
                        UsageSpendSheetUiState(
                            isVisible = true,
                            selectedPeriod = UsagePeriodUi.LIFETIME,
                            totalCostLabel = "$0.006700",
                            yourKeysRows = emptyList(),
                        ),
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithTag("usage_spend_provided").assertDoesNotExist()
        composeExtension.onNodeWithTag("usage_spend_total").assertDoesNotExist()
    }

    @Test
    fun `ENC_1138 lifetime view keeps the empty state line`() {
        composeExtension.setContent {
            EnclaveTheme {
                UsageSpendBottomSheet(
                    state =
                        UsageSpendSheetUiState(
                            isVisible = true,
                            selectedPeriod = UsagePeriodUi.LIFETIME,
                            totalCostLabel = "$0",
                            yourKeysRows = emptyList(),
                            emptyMessage = "No usage recorded",
                        ),
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithTag("usage_spend_empty").assertExists()
        composeExtension.onNodeWithText("No usage recorded").assertExists()
    }

    @Test
    fun `TEL_012 settings sheet surfaces missing cost turn count`() {
        composeExtension.setContent {
            EnclaveTheme {
                UsageSpendBottomSheet(
                    state =
                        UsageSpendSheetUiState(
                            isVisible = true,
                            selectedPeriod = UsagePeriodUi.LIFETIME,
                            totalCostLabel = "$0.005500",
                            yourKeysRows = emptyList(),
                            missingCostTurnsLabel = "1",
                            providerRows =
                                listOf(
                                    UsageSpendProviderRowUi("LiteRT", "Unknown", 1, "Unknown · 1 turn", "1 turn"),
                                ),
                        ),
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithTag("telemetry_metric_missing_cost").assertExists()
        composeExtension.onNodeWithText("1").assertExists()
        composeExtension.onNodeWithText("LiteRT").assertExists()
    }
}
