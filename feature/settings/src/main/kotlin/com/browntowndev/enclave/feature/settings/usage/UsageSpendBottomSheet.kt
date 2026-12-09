package com.browntowndev.enclave.feature.settings.usage

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveGroupDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryBreakdownRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryMetricPanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryMetricRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetrySectionTitle
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryStatsSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.settings.UsagePeriodUi
import com.browntowndev.enclave.feature.settings.UsageSpendSheetUiState
import com.browntowndev.enclave.feature.settings.bodyMedium
import com.browntowndev.enclave.feature.settings.labelLarge

@Composable
fun UsageSpendBottomSheet(
    state: UsageSpendSheetUiState,
    onDismiss: () -> Unit,
    onPeriodChange: (UsagePeriodUi) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (!state.isVisible) return
    val periodOptions = listOf("Lifetime", "Current month")
    val selectedPeriodIndex =
        when (state.selectedPeriod) {
            UsagePeriodUi.LIFETIME -> 0
            UsagePeriodUi.CURRENT_MONTH -> 1
        }
    EnclaveTelemetryStatsSheet(
        title = "Usage & spend",
        subtitle = "API inference costs across providers",
        onDismiss = onDismiss,
        sheetTestTag = "usage_spend_sheet",
        modifier = modifier,
    ) {
        EnclaveSegmentedControl(
            options = periodOptions,
            selectedIndex = selectedPeriodIndex,
            onOptionSelected = { index ->
                onPeriodChange(
                    when (index) {
                        0 -> UsagePeriodUi.LIFETIME
                        else -> UsagePeriodUi.CURRENT_MONTH
                    },
                )
            },
            modifier =
                Modifier
                    .padding(bottom = ShippopotamusSpacing.s4)
                    .testTag("usage_spend_period_control"),
        )
        Text(
            text =
                when (state.selectedPeriod) {
                    UsagePeriodUi.LIFETIME -> "Lifetime"
                    UsagePeriodUi.CURRENT_MONTH -> "Current Month"
                },
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.testTag("usage_spend_period"),
        )
        EnclaveTelemetryMetricPanel(
            modifier =
                Modifier
                    .padding(top = ShippopotamusSpacing.s4)
                    .testTag("usage_spend_total"),
        ) {
            EnclaveTelemetryMetricRow(
                label = "Total spend",
                value = state.totalCostLabel,
                testTagSuffix = "total",
            )
        }
        state.emptyMessage?.let { message ->
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier =
                    Modifier
                        .padding(top = ShippopotamusSpacing.s4)
                        .testTag("usage_spend_empty"),
            )
        }
        if (state.providerRows.isNotEmpty()) {
            EnclaveTelemetrySectionTitle(title = "By provider")
            EnclaveTelemetryMetricPanel {
                state.providerRows.forEach { row ->
                    EnclaveTelemetryBreakdownRow(
                        primaryLabel = row.providerLabel,
                        costLabel = row.costLabel,
                        secondaryLabel = "${row.turnCount} turn${if (row.turnCount == 1) "" else "s"}",
                        testTagSuffix = row.providerLabel,
                    )
                    if (row != state.providerRows.last()) {
                        EnclaveGroupDivider()
                    }
                }
            }
        }
        state.missingCostTurnsLabel?.let { label ->
            EnclaveTelemetryMetricPanel(modifier = Modifier.padding(top = ShippopotamusSpacing.s4)) {
                EnclaveTelemetryMetricRow(
                    label = "Turns without cost",
                    value = label,
                    testTagSuffix = "missing_cost",
                )
            }
        }
    }
}
