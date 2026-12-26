package com.browntowndev.enclave.domain.model.telemetry

import java.math.BigDecimal
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

internal const val MONTH_END_HOUR = 23
private const val MONTH_END_MINUTE = 59
private const val MONTH_END_SECOND = 59
private const val MONTH_END_NANOS = 999_000_000

internal fun filterByPeriod(
    rows: List<TurnTelemetry>,
    period: UsagePeriod,
    now: Instant,
    zoneId: ZoneId,
): List<TurnTelemetry> =
    when (period) {
        UsagePeriod.LIFETIME -> rows
        UsagePeriod.CURRENT_MONTH -> {
            val start =
                requireNotNull(periodStartMs(period, now, zoneId)) {
                    "CURRENT_MONTH period always has a start"
                }
            val end =
                requireNotNull(periodEndMs(period, now, zoneId)) {
                    "CURRENT_MONTH period always has an end"
                }
            rows.filter { row ->
                val completed = row.completedAtMs ?: return@filter false
                completed in start..end
            }
        }
    }

internal fun periodStartMs(
    period: UsagePeriod,
    now: Instant,
    zoneId: ZoneId,
): Long? =
    when (period) {
        UsagePeriod.LIFETIME -> null
        UsagePeriod.CURRENT_MONTH ->
            YearMonth
                .from(now.atZone(zoneId))
                .atDay(1)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()
    }

internal fun periodEndMs(
    period: UsagePeriod,
    now: Instant,
    zoneId: ZoneId,
): Long? =
    when (period) {
        UsagePeriod.LIFETIME -> null
        UsagePeriod.CURRENT_MONTH ->
            YearMonth
                .from(now.atZone(zoneId))
                .atEndOfMonth()
                .atTime(MONTH_END_HOUR, MONTH_END_MINUTE, MONTH_END_SECOND, MONTH_END_NANOS)
                .atZone(zoneId)
                .toInstant()
                .toEpochMilli()
    }

internal fun providerBreakdown(rows: List<TurnTelemetry>): List<ProviderTelemetryBreakdown> =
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

internal fun modelBreakdown(rows: List<TurnTelemetry>): List<ModelTelemetryBreakdown> =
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

internal fun singleProviderLabel(labels: List<String>): String? =
    when (labels.distinct().size) {
        0 -> null
        1 -> labels.first()
        else -> "Multiple providers"
    }

internal fun singleModelLabel(labels: List<String>): String? =
    when (labels.distinct().size) {
        0 -> null
        1 -> labels.first()
        else -> "Multiple models"
    }
