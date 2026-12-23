package com.browntowndev.enclave.feature.chat.stats

import com.browntowndev.enclave.domain.model.telemetry.ChatTelemetrySummary
import com.browntowndev.enclave.domain.model.telemetry.MessageTelemetrySummary
import java.math.BigDecimal
import javax.inject.Inject

class ChatTelemetryUiMapper
    @Inject
    constructor() {
        fun mapResponseStats(summary: MessageTelemetrySummary): ResponseStatsSheetUiState {
            if (summary.requestCount == 0) {
                return ResponseStatsSheetUiState(
                    title = "Response statistics",
                    availabilityMessage = "Telemetry unavailable for this response",
                    providerLabel = NOT_AVAILABLE,
                    modelLabel = NOT_AVAILABLE,
                    metricRows =
                        listOf(
                            responseMetric("Provider", NOT_AVAILABLE),
                            responseMetric("Cost", NOT_AVAILABLE),
                        ),
                )
            }
            val row = summary.requestRows.singleOrNull()
            return ResponseStatsSheetUiState(
                title = "Response statistics",
                providerLabel = summary.providerLabel ?: row?.providerLabel ?: NOT_AVAILABLE,
                modelLabel = summary.modelLabel ?: row?.modelLabel ?: NOT_AVAILABLE,
                metricRows = responseMetricRows(summary),
            )
        }

        fun mapChatStats(summary: ChatTelemetrySummary): ChatStatsSheetUiState =
            ChatStatsSheetUiState(
                title = "Chat statistics",
                summaryRows =
                    listOf(
                        summaryMetric("Total cost", formatCost(summary.totalCostUsd, hasAnyCost = summary.totalCostUsd > BigDecimal.ZERO)),
                        summaryMetric("Average TTFT", formatTtft(summary.averageTtftMs)),
                        summaryMetric("Average output speed", formatSpeed(summary.averageOutputTokensPerSecond)),
                        summaryMetric("Input tokens", formatInt(summary.peakInputTokensNormalized)),
                        summaryMetric(
                            "Total prompt tokens (all API calls)",
                            formatInt(summary.totalInputTokensNormalized),
                        ),
                        summaryMetric("Output tokens", summary.totalOutputTokens.toString()),
                        summaryMetric("Reasoning tokens", summary.totalReasoningTokens.toString()),
                        summaryMetric("Cache read tokens", formatInt(summary.peakCacheReadInputTokens)),
                        summaryMetric(
                            "Total cache read (all API calls)",
                            formatInt(summary.totalCacheReadInputTokens),
                        ),
                        summaryMetric("Cache write tokens", formatInt(summary.peakCacheWriteInputTokens)),
                        summaryMetric(
                            "Total cache write (all API calls)",
                            formatInt(summary.totalCacheWriteInputTokens),
                        ),
                        summaryMetric("Cache hit rate", formatPercent(summary.cacheHitRatePercent)),
                    ),
                providerBreakdownRows =
                    summary.providerBreakdown.map { row ->
                        ProviderBreakdownRowUi(
                            label = row.providerLabel,
                            costLabel =
                                formatCost(
                                    row.totalCostUsd,
                                    hasAnyCost = row.totalCostUsd != null,
                                ),
                            turnCount = row.turnCount,
                            requestCount = row.requestCount.takeIf { it > 1 },
                        )
                    },
                modelBreakdownRows =
                    summary.modelBreakdown.map { row ->
                        ModelBreakdownRowUi(
                            label = row.modelLabel,
                            costLabel =
                                formatCost(
                                    row.totalCostUsd,
                                    hasAnyCost = row.totalCostUsd != null,
                                ),
                            outputTokens = row.outputTokens,
                        )
                    },
            )

    }
