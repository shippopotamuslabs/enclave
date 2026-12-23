package com.browntowndev.enclave.feature.chat.stats

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveGroupDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryBreakdownRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryMetricPanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryMetricRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetrySectionTitle
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTelemetryStatsSheet

@Composable
fun ChatStatsBottomSheet(
    state: ChatStatsSheetUiState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.isVisible) return
    EnclaveTelemetryStatsSheet(
        title = state.title,
        onDismiss = onDismiss,
        sheetTestTag = "chat_stats_sheet",
        modifier = modifier,
    ) {
        ChatStatsSheetContent(state = state)
    }
}

/**
 * Inner content of [ChatStatsBottomSheet], split out so screenshot tests can
 * stage it inside the exact ENC-443 spec sheet chrome (the live
 * `EnclaveModalBottomSheet` records blank in the preview harness).
 */
@Composable
internal fun ChatStatsSheetContent(state: ChatStatsSheetUiState) {
    Column(modifier = Modifier.testTag("chat_stats_title")) {
        ChatStatsSummarySection(rows = state.summaryRows)
        if (state.providerBreakdownRows.isNotEmpty()) {
            ChatStatsProviderSection(rows = state.providerBreakdownRows)
        }
        if (state.modelBreakdownRows.isNotEmpty()) {
            ChatStatsModelSection(rows = state.modelBreakdownRows)
        }
    }
}

@Composable
private fun ChatStatsSummarySection(rows: List<SummaryMetricRowUi>) {
    EnclaveTelemetrySectionTitle(title = "Summary")
    EnclaveTelemetryMetricPanel {
        rows.forEach { row ->
            EnclaveTelemetryMetricRow(
                label = row.label,
                value = row.value,
                testTagSuffix = row.label.lowercase().replace(' ', '_'),
            )
        }
    }
}

@Composable
private fun ChatStatsProviderSection(rows: List<ProviderBreakdownRowUi>) {
    EnclaveTelemetrySectionTitle(title = "By provider")
    EnclaveTelemetryMetricPanel {
        rows.forEach { row ->
            val requestSuffix = row.requestCount?.let { " · $it requests" }.orEmpty()
            EnclaveTelemetryBreakdownRow(
                primaryLabel = row.label,
                costLabel = row.costLabel,
                secondaryLabel = "${row.turnCount} turn${if (row.turnCount == 1) "" else "s"}$requestSuffix",
                testTagSuffix = "provider_${row.label}",
            )
            if (row != rows.last()) {
                EnclaveGroupDivider()
            }
        }
    }
}

@Composable
private fun ChatStatsModelSection(rows: List<ModelBreakdownRowUi>) {
    EnclaveTelemetrySectionTitle(title = "By model")
    EnclaveTelemetryMetricPanel {
        rows.forEach { row ->
            EnclaveTelemetryBreakdownRow(
                primaryLabel = row.label,
                costLabel = row.costLabel,
                secondaryLabel = "${row.outputTokens} output tokens",
                testTagSuffix = "model_${row.label}",
            )
            if (row != rows.last()) {
                EnclaveGroupDivider()
            }
        }
    }
}
