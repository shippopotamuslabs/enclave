package com.browntowndev.enclave.domain.model.telemetry

import java.math.BigDecimal

/** Provider and model breakdowns for [TelemetrySummaryBuilder] summaries. */
internal object TelemetrySummaryBreakdown {
    fun providerBreakdown(rows: List<TurnTelemetry>): List<ProviderTelemetryBreakdown> =
        rows
            .groupBy { it.providerLabel }
            .map { (providerLabel, providerRows) ->
                ProviderTelemetryBreakdown(
                    providerLabel = providerLabel,
                    totalCostUsd =
                        providerRows
                            .mapNotNull { it.costUsd }
                            .fold(BigDecimal.ZERO) { acc, value -> acc + value }
                            .takeIf { providerRows.any { it.costUsd != null } },
                    turnCount = providerRows.map { it.messageId }.distinct().size,
                    requestCount = providerRows.size,
                    totalTokens =
                        providerRows.sumOf {
                            (TelemetrySummaryBuilder.normalizedInputTokens(it) ?: 0) + (it.outputTokens ?: 0)
                        },
                )
            }

    fun modelBreakdown(rows: List<TurnTelemetry>): List<ModelTelemetryBreakdown> =
        rows
            .groupBy { it.modelLabel }
            .map { (modelLabel, modelRows) ->
                ModelTelemetryBreakdown(
                    modelLabel = modelLabel,
                    totalCostUsd =
                        modelRows
                            .mapNotNull { it.costUsd }
                            .fold(BigDecimal.ZERO) { acc, value -> acc + value }
                            .takeIf { modelRows.any { it.costUsd != null } },
                    outputTokens = modelRows.mapNotNull { it.outputTokens }.sum(),
                    turnCount = modelRows.map { it.messageId }.distinct().size,
                    requestCount = modelRows.size,
                )
            }

    fun singleProviderLabel(labels: List<String>): String? =
        when (labels.distinct().size) {
            0 -> null
            1 -> labels.first()
            else -> "Multiple providers"
        }

    fun singleModelLabel(labels: List<String>): String? =
        when (labels.distinct().size) {
            0 -> null
            1 -> labels.first()
            else -> "Multiple models"
        }
}
