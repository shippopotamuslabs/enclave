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

    @Test
    fun `TEL_007 settings lifetime view shows provider spend totals`() {
        composeExtension.setContent {
            EnclaveTheme {
                UsageSpendBottomSheet(
                    state =
                        UsageSpendSheetUiState(
                            isVisible = true,
                            selectedPeriod = UsagePeriodUi.LIFETIME,
                            totalCostLabel = "$0.006700",
                            providerRows =
                                listOf(
                                    UsageSpendProviderRowUi("OpenAI", "$0.002500", 1),
                                    UsageSpendProviderRowUi("Anthropic", "$0.003000", 1),
                                    UsageSpendProviderRowUi("OpenRouter", "$0.001200", 1),
                                    UsageSpendProviderRowUi("LiteRT", "Unknown", 1),
                                ),
                        ),
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithTag("usage_spend_period").assertExists()
        composeExtension.onNodeWithTag("usage_spend_total").assertExists()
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
    fun `ENC_1155 sheet shows provided pool split alongside local estimate`() {
        composeExtension.setContent {
            EnclaveTheme {
                UsageSpendBottomSheet(
                    state =
                        UsageSpendSheetUiState(
                            isVisible = true,
                            selectedPeriod = UsagePeriodUi.CURRENT_MONTH,
                            totalCostLabel = "$0.006700",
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
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithTag("usage_spend_provided").assertExists()
        composeExtension.onNodeWithTag("usage_spend_provided_meter").assertExists()
        composeExtension.onNodeWithTag("usage_spend_provided_headline").assertExists()
        composeExtension.onNodeWithTag("telemetry_metric_provided_tokens").assertExists()
        composeExtension.onNodeWithTag("telemetry_metric_provided_compute").assertExists()
        composeExtension.onNodeWithTag("telemetry_metric_provided_reserved").assertExists()
        composeExtension.onNodeWithText("Enclave Cloud pool (monthly)").assertExists()
        composeExtension.onNodeWithText("$16.5 of $50 this period").assertExists()
        composeExtension.onNodeWithText("Resets Jan 1, 2027").assertExists()
        composeExtension.onNodeWithText("$33.5").assertExists()
        composeExtension.onNodeWithText("Total spend (local estimate)").assertExists()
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
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithTag("usage_spend_provided").assertExists()
        composeExtension.onNodeWithTag("usage_spend_provided_meter").assertDoesNotExist()
        composeExtension.onNodeWithText("$16.5 of $50 this period").assertDoesNotExist()
        composeExtension.onNodeWithText("Total spend (local estimate)").assertExists()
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
                        ),
                    onDismiss = {},
                )
            }
        }

        composeExtension.onNodeWithTag("usage_spend_provided").assertDoesNotExist()
        composeExtension.onNodeWithTag("usage_spend_total").assertExists()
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
                            missingCostTurnsLabel = "1",
                            providerRows =
                                listOf(
                                    UsageSpendProviderRowUi("LiteRT", "Unknown", 1),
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
