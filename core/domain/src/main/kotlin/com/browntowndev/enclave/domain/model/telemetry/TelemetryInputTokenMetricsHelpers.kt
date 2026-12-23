package com.browntowndev.enclave.domain.model.telemetry

internal fun peakPromptRowPerMessage(rows: List<TurnTelemetry>): List<TurnTelemetry> =
    rows
        .groupBy { it.messageId }
        .values
        .mapNotNull { messageRows -> messageRows.maxByOrNull { normalizedInputOrMin(it) } }

internal fun normalizedInputOrMin(row: TurnTelemetry): Int =
    TelemetrySummaryBuilder.normalizedInputTokens(row) ?: Int.MIN_VALUE
