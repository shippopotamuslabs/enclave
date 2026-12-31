package com.browntowndev.enclave.feature.chat.stats

import com.browntowndev.enclave.domain.model.telemetry.TelemetryCostStatus
import com.browntowndev.enclave.domain.util.formatFixed
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

internal fun summaryMetric(
    label: String,
    value: String,
) = SummaryMetricRowUi(label = label, value = value)

internal fun formatCost(
    value: BigDecimal?,
    costStatus: TelemetryCostStatus = TelemetryCostStatus.EXACT,
): String =
    when {
        value != null -> "$" + value.setScale(6, RoundingMode.HALF_UP).toPlainString()
        costStatus == TelemetryCostStatus.ESTIMATED -> UNKNOWN
        costStatus == TelemetryCostStatus.UNAVAILABLE -> NOT_AVAILABLE
        else -> UNKNOWN
    }

internal fun formatCost(
    value: BigDecimal?,
    hasAnyCost: Boolean,
): String =
    when {
        value != null -> "$" + value.setScale(6, RoundingMode.HALF_UP).toPlainString()
        !hasAnyCost -> UNKNOWN
        else -> UNKNOWN
    }

internal fun formatCostStatus(status: TelemetryCostStatus): String =
    when (status) {
        TelemetryCostStatus.EXACT -> "Exact"
        TelemetryCostStatus.ESTIMATED -> "Estimated"
        TelemetryCostStatus.UNAVAILABLE -> "Unavailable"
    }

internal fun formatTtft(ms: Long?): String =
    if (ms == null) {
        NOT_AVAILABLE
    } else {
        "$ms ms"
    }

internal fun formatSpeed(speed: Double?): String =
    if (speed == null) {
        NOT_AVAILABLE
    } else {
        "${speed.formatFixed(1, Locale.US)} tok/s"
    }

internal fun formatPercent(value: Double?): String =
    if (value == null) {
        NOT_AVAILABLE
    } else {
        "${value.formatFixed(1, Locale.US)}%"
    }

internal fun formatInt(value: Int?): String = value?.toString() ?: NOT_AVAILABLE
