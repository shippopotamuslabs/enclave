package com.browntowndev.enclave.feature.chat.stats

import androidx.compose.runtime.Immutable

@Immutable
data class ResponseMetricRowUi(
    val label: String,
    val value: String,
)

@Immutable
data class ResponseStatsSheetUiState(
    val isVisible: Boolean = false,
    val messageId: String? = null,
    val title: String = "",
    val providerLabel: String = "",
    val modelLabel: String = "",
    val metricRows: List<ResponseMetricRowUi> = emptyList(),
    val availabilityMessage: String? = null,
)

@Immutable
data class SummaryMetricRowUi(
    val label: String,
    val value: String,
)

@Immutable
data class ProviderBreakdownRowUi(
    val label: String,
    val costLabel: String,
    val turnCount: Int,
    val requestCount: Int? = null,
)

@Immutable
data class ModelBreakdownRowUi(
    val label: String,
    val costLabel: String,
    val outputTokens: Int,
)

@Immutable
data class ChatStatsSheetUiState(
    val isVisible: Boolean = false,
    val title: String = "",
    val summaryRows: List<SummaryMetricRowUi> = emptyList(),
    val providerBreakdownRows: List<ProviderBreakdownRowUi> = emptyList(),
    val modelBreakdownRows: List<ModelBreakdownRowUi> = emptyList(),
)
