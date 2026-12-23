package com.browntowndev.enclave.domain.model.telemetry

import java.math.RoundingMode

internal fun aggregateCostStatus(rows: List<TurnTelemetry>): TelemetryCostStatus {
    val costRows = rows.filter { it.costUsd != null }
    if (costRows.isEmpty()) return TelemetryCostStatus.UNAVAILABLE
    return when {
        costRows.all { it.costStatus == TelemetryCostStatus.EXACT } -> TelemetryCostStatus.EXACT
        costRows.any { it.costStatus == TelemetryCostStatus.ESTIMATED } -> TelemetryCostStatus.ESTIMATED
        else -> TelemetryCostStatus.UNAVAILABLE
    }
}

internal fun averageTtft(rows: List<TurnTelemetry>): Long? {
    val samples =
        rows.mapNotNull { row ->
            val first = row.firstOutputTokenAtMs ?: return@mapNotNull null
            first - row.requestStartedAtMs
        }
    if (samples.isEmpty()) return null
    return samples.average().toLong()
}

internal fun weightedOutputSpeed(rows: List<TurnTelemetry>): Double? {
    var totalOutput = 0
    var totalDurationMs = 0L
    rows.forEach { row ->
        val output = row.outputTokens ?: return@forEach
        val first = row.firstOutputTokenAtMs ?: return@forEach
        val completed = row.completedAtMs ?: return@forEach
        val durationMs = completed - first
        if (durationMs <= 0L) return@forEach
        totalOutput += output
        totalDurationMs += durationMs
    }
    if (totalDurationMs <= 0L || totalOutput == 0) return null
    val seconds = totalDurationMs.toDouble() / 1000.0
    return (totalOutput / seconds).toBigDecimal().setScale(1, RoundingMode.HALF_UP).toDouble()
}

internal fun sumOrNull(
    rows: List<TurnTelemetry>,
    selector: (TurnTelemetry) -> Int?,
): Int? {
    if (rows.none { selector(it) != null }) return null
    return rows.mapNotNull(selector).sum()
}
