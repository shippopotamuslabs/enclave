package com.browntowndev.enclave.feature.settings.usage

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveGroupDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryBreakdownRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryMetricPanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryMetricRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetrySectionTitle
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryStatsSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.settings.ProvidedUsageMeterStateUi
import com.browntowndev.enclave.feature.settings.ProvidedUsageSectionUi
import com.browntowndev.enclave.feature.settings.UsagePeriodUi
import com.browntowndev.enclave.feature.settings.UsageSpendSheetUiState

@Composable
fun UsageSpendBottomSheet(
    state: UsageSpendSheetUiState,
    onDismiss: () -> Unit,
    onPeriodChange: (UsagePeriodUi) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (!state.isVisible) return
    EnclaveTelemetryStatsSheet(
        title = "Usage & spend",
        subtitle = "API inference costs across providers",
        onDismiss = onDismiss,
        sheetTestTag = "usage_spend_sheet",
        modifier = modifier,
    ) {
        UsageSpendSheetContent(state = state, onPeriodChange = onPeriodChange)
    }
}

/**
 * Sheet body, split out so screenshot tests can stage it inside the shared
 * `EnclaveStagedSheet` harness (ENC-1155 goldens; live-sheet goldens record
 * blank before the enter animation settles, ENC-443).
 */
@Composable
internal fun ColumnScope.UsageSpendSheetContent(
    state: UsageSpendSheetUiState,
    onPeriodChange: (UsagePeriodUi) -> Unit = {},
) {
    UsagePeriodSection(selectedPeriod = state.selectedPeriod, onPeriodChange = onPeriodChange)
    ProvidedUsageSection(section = state.providedUsage, selectedPeriod = state.selectedPeriod)
    UsageSpendTotalsSection(state = state)
    UsageProviderRows(rows = state.providerRows)
    UsageMissingCostPanel(state = state)
}

@Composable
private fun UsagePeriodSection(
    selectedPeriod: UsagePeriodUi,
    onPeriodChange: (UsagePeriodUi) -> Unit,
) {
    val periodOptions = listOf("Lifetime", "Current month")
    val selectedPeriodIndex =
        when (selectedPeriod) {
            UsagePeriodUi.LIFETIME -> 0
            UsagePeriodUi.CURRENT_MONTH -> 1
        }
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
            when (selectedPeriod) {
                UsagePeriodUi.LIFETIME -> "Lifetime"
                UsagePeriodUi.CURRENT_MONTH -> "Current Month"
            },
        style = EnclaveThemeAccessor.spec.typography.labelLarge,
        color = EnclaveThemeAccessor.colors.textMuted,
        modifier = Modifier.testTag("usage_spend_period"),
    )
}

@Composable
private fun UsageSpendTotalsSection(state: UsageSpendSheetUiState) {
    EnclaveTelemetryMetricPanel(
        modifier =
            Modifier
                .padding(top = ShippopotamusSpacing.s4)
                .testTag("usage_spend_total"),
    ) {
        EnclaveTelemetryMetricRow(
            label = "Total spend (local estimate)",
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
}

@Composable
private fun UsageMissingCostPanel(state: UsageSpendSheetUiState) {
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

@Composable
private fun UsageProviderRows(rows: List<com.browntowndev.enclave.feature.settings.UsageSpendProviderRowUi>) {
    if (rows.isNotEmpty()) {
        EnclaveTelemetrySectionTitle(title = "By provider")
        EnclaveTelemetryMetricPanel {
            rows.forEach { row ->
                EnclaveTelemetryBreakdownRow(
                    primaryLabel = row.providerLabel,
                    costLabel = row.costLabel,
                    secondaryLabel = "${row.turnCount} turn${if (row.turnCount == 1) "" else "s"}",
                    testTagSuffix = row.providerLabel,
                )
                if (row != rows.last()) {
                    EnclaveGroupDivider()
                }
            }
        }
    }
}

@Composable
private fun ProvidedUsageSection(
    section: ProvidedUsageSectionUi,
    selectedPeriod: UsagePeriodUi,
) {
    when (section) {
        ProvidedUsageSectionUi.Hidden -> Unit
        ProvidedUsageSectionUi.Loading ->
            ProvidedSimplePanel(label = "Enclave Cloud pool", value = "Loading…", testTagSuffix = "provided_loading")

        is ProvidedUsageSectionUi.Success ->
            ProvidedSuccessPanel(
                section = section,
                showMeter = selectedPeriod == UsagePeriodUi.CURRENT_MONTH,
            )

        is ProvidedUsageSectionUi.Error ->
            ProvidedSimplePanel(label = "Enclave Cloud pool", value = section.message, testTagSuffix = "provided_error")
    }
}

@Composable
private fun ProvidedSimplePanel(
    label: String,
    value: String,
    testTagSuffix: String,
) {
    EnclaveTelemetrySectionTitle(title = "Enclave Cloud pool (monthly)")
    EnclaveTelemetryMetricPanel(modifier = Modifier.testTag("usage_spend_provided")) {
        EnclaveTelemetryMetricRow(
            label = label,
            value = value,
            testTagSuffix = testTagSuffix,
        )
    }
}

@Composable
private fun ProvidedSuccessPanel(
    section: ProvidedUsageSectionUi.Success,
    showMeter: Boolean,
) {
    EnclaveTelemetrySectionTitle(title = "Enclave Cloud pool (monthly)")
    EnclaveTelemetryMetricPanel(modifier = Modifier.testTag("usage_spend_provided")) {
        if (showMeter) {
            ProvidedUsageMeter(section = section)
        }
        EnclaveTelemetryMetricRow(
            label = "Plan",
            value = section.planLabel,
            testTagSuffix = "provided_plan",
        )
        EnclaveTelemetryMetricRow(
            label = "Allowance",
            value = section.allowanceLabel,
            testTagSuffix = "provided_allowance",
        )
        EnclaveTelemetryMetricRow(
            label = "Used",
            value = section.usedLabel,
            testTagSuffix = "provided_used",
        )
        EnclaveTelemetryMetricRow(
            label = "Remaining",
            value = section.remainingLabel,
            testTagSuffix = "provided_remaining",
        )
        EnclaveTelemetryMetricRow(
            label = "Tokens",
            value = section.tokensLabel,
            testTagSuffix = "provided_tokens",
        )
        EnclaveTelemetryMetricRow(
            label = "Compute",
            value = section.computeLabel,
            testTagSuffix = "provided_compute",
        )
        section.reservedLabel?.let { reserved ->
            EnclaveTelemetryMetricRow(
                label = "Reserved (held)",
                value = reserved,
                testTagSuffix = "provided_reserved",
            )
        }
    }
}

// Current-month only (ENC-578): the Lifetime tab keeps the totals
// rows above with no meter. Headline and fill share the mapper's
// settled-plus-reserved numerator; the rows below stay settled only.
@Composable
private fun ProvidedUsageMeter(section: ProvidedUsageSectionUi.Success) {
    val colors = EnclaveThemeAccessor.colors
    Text(
        text = section.meterHeadlineLabel,
        style = EnclaveThemeAccessor.spec.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = colors.textPrimary,
        modifier =
            Modifier
                .padding(horizontal = ShippopotamusSpacing.s16, vertical = ShippopotamusSpacing.s8)
                .testTag("usage_spend_provided_headline"),
    )
    LinearProgressIndicator(
        progress = { section.meterFillFraction },
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ShippopotamusSpacing.s16)
                .height(ShippopotamusSpacing.s8)
                .testTag("usage_spend_provided_meter"),
        color =
            when (section.meterState) {
                ProvidedUsageMeterStateUi.NORMAL -> colors.accent
                ProvidedUsageMeterStateUi.NEAR_CAP -> colors.warning
                ProvidedUsageMeterStateUi.EXHAUSTED -> colors.error
            },
        trackColor = colors.surfaceSunken,
    )
    section.periodLabel?.let { label ->
        Text(
            text = label,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = colors.textMuted,
            modifier =
                Modifier
                    .padding(horizontal = ShippopotamusSpacing.s16, vertical = ShippopotamusSpacing.s4)
                    .testTag("usage_spend_provided_period"),
        )
    }
    section.meterStatusLabel?.let { label ->
        Text(
            text = label,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color =
                when (section.meterState) {
                    ProvidedUsageMeterStateUi.EXHAUSTED -> colors.error
                    else -> colors.warning
                },
            modifier =
                Modifier
                    .padding(horizontal = ShippopotamusSpacing.s16, vertical = ShippopotamusSpacing.s4)
                    .testTag("usage_spend_provided_status"),
        )
    }
}
