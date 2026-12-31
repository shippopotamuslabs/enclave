package com.browntowndev.enclave.domain.model.telemetry

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/** Usage-period filtering and boundaries for [TelemetrySummaryBuilder]. */
internal object TelemetrySummaryPeriod {
    private const val MONTH_END_HOUR = 23
    private const val MONTH_END_MINUTE = 59
    private const val MONTH_END_SECOND = 59
    private const val MONTH_END_NANOS = 999_000_000

    fun filterByPeriod(
        rows: List<TurnTelemetry>,
        period: UsagePeriod,
        now: Instant,
        zoneId: ZoneId,
    ): List<TurnTelemetry> =
        when (period) {
            UsagePeriod.LIFETIME -> rows
            UsagePeriod.CURRENT_MONTH -> {
                val start =
                    requireNotNull(startMs(period, now, zoneId)) {
                        "CURRENT_MONTH period always has a start"
                    }
                val end =
                    requireNotNull(endMs(period, now, zoneId)) {
                        "CURRENT_MONTH period always has an end"
                    }
                rows.filter { row ->
                    val completed = row.completedAtMs ?: return@filter false
                    completed in start..end
                }
            }
        }

    fun startMs(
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

    fun endMs(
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
}
