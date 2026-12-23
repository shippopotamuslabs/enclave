package com.browntowndev.enclave.feature.chat.stats

import com.browntowndev.enclave.domain.model.telemetry.MessageTelemetrySummary
import com.browntowndev.enclave.domain.model.telemetry.TelemetryCostSource
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySummaryBuilder
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import java.math.RoundingMode

internal const val NOT_AVAILABLE = "Not available"
internal const val UNKNOWN = "Unknown"


internal fun responseMetricRows(summary: MessageTelemetrySummary): List<ResponseMetricRowUi> {
    val single = summary.requestRows.singleOrNull()
    val metrics =
        mutableListOf<ResponseMetricRowUi>().apply {
            addAll(identityMetricRows(summary, single))
            addAll(tokenMetricRows(summary, single))
            addAll(cacheMetricRows(summary, single))
            add(responseMetric("Cost", formatCost(summary.totalCostUsd, summary.costStatus)))
            add(responseMetric("Cost status", formatCostStatus(summary.costStatus)))
        }
    appendBillingTotalRows(summary, metrics)
    if (single?.costSource == TelemetryCostSource.SAVED_MODEL_PRICING) {
        metrics.add(responseMetric("Cost source", "Saved model pricing"))
    }
    return metrics
}

internal fun identityMetricRows(
    summary: MessageTelemetrySummary,
    single: TurnTelemetry?,
): List<ResponseMetricRowUi> =
    listOf(
        responseMetric("Provider", summary.providerLabel ?: single?.providerLabel ?: NOT_AVAILABLE),
        responseMetric("Model", summary.modelLabel ?: single?.modelLabel ?: NOT_AVAILABLE),
        responseMetric("Model requests", summary.requestCount.toString()),
    )

internal fun tokenMetricRows(
    summary: MessageTelemetrySummary,
    single: TurnTelemetry?,
): List<ResponseMetricRowUi> =
    listOf(
        responseMetric("Time to first token", formatTtft(summary.averageTtftMs ?: single?.ttftMs())),
        responseMetric(
            "Output speed",
            formatSpeed(summary.averageOutputTokensPerSecond ?: single?.outputTokensPerSecond()),
        ),
        responseMetric("Output tokens", formatInt(summary.totalOutputTokens ?: single?.outputTokens)),
        responseMetric(
            "Reasoning tokens",
            formatInt(summary.totalReasoningTokens ?: single?.reasoningTokens),
        ),
        responseMetric(
            "Input tokens",
            formatInt(
                summary.totalInputTokensNormalized
                    ?: single?.let { TelemetrySummaryBuilder.normalizedInputTokens(it) },
            ),
        ),
    )

internal fun cacheMetricRows(
    summary: MessageTelemetrySummary,
    single: TurnTelemetry?,
): List<ResponseMetricRowUi> =
    listOf(
        responseMetric(
            "Cache read input tokens",
            formatInt(summary.peakCacheReadInputTokens ?: single?.cacheReadInputTokens),
        ),
        responseMetric(
            "Cache write input tokens",
            formatInt(
                summary.peakCacheWriteInputTokens
                    ?: single?.cacheWriteInputTokens
                    ?: single?.cacheCreationInputTokens,
            ),
        ),
        responseMetric("Cache hit rate", formatPercent(summary.cacheHitRatePercent)),
    )

internal fun appendBillingTotalRows(
    summary: MessageTelemetrySummary,
    metrics: MutableList<ResponseMetricRowUi>,
) {
    if (summary.requestCount <= 1) return
    appendIfBillingDiffers(
        metrics = metrics,
        label = "Total prompt tokens (all API calls)",
        billingValue = summary.billingInputTokensNormalized,
        peakValue = summary.totalInputTokensNormalized,
    )
    appendIfBillingDiffers(
        metrics = metrics,
        label = "Total cache read (all API calls)",
        billingValue = summary.totalCacheReadInputTokens,
        peakValue = summary.peakCacheReadInputTokens,
    )
    appendIfBillingDiffers(
        metrics = metrics,
        label = "Total cache write (all API calls)",
        billingValue = summary.totalCacheWriteInputTokens,
        peakValue = summary.peakCacheWriteInputTokens,
    )
}

internal fun appendIfBillingDiffers(
    metrics: MutableList<ResponseMetricRowUi>,
    label: String,
    billingValue: Int?,
    peakValue: Int?,
) {
    if (billingValue == null || billingValue == peakValue) return
    metrics.add(responseMetric(label, formatInt(billingValue)))
}

internal fun TurnTelemetry.ttftMs(): Long? = firstOutputTokenAtMs?.let { first -> first - requestStartedAtMs }

internal fun TurnTelemetry.outputTokensPerSecond(): Double? {
    val output = outputTokens ?: return null
    val first = firstOutputTokenAtMs ?: return null
    val completed = completedAtMs ?: return null
    val durationMs = completed - first
    if (durationMs <= 0L) return null
    return (output.toDouble() / (durationMs.toDouble() / 1000.0))
        .toBigDecimal()
        .setScale(1, RoundingMode.HALF_UP)
        .toDouble()
}

internal fun responseMetric(
    label: String,
    value: String,
) = ResponseMetricRowUi(label = label, value = value)
