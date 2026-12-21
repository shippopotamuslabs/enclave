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
