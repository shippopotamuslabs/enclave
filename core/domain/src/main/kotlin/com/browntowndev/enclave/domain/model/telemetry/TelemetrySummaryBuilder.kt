package com.browntowndev.enclave.domain.model.telemetry

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId

object TelemetrySummaryBuilder {
    fun buildMessageSummary(
        messageId: MessageId,
        rows: List<TurnTelemetry>,
    ): MessageTelemetrySummary {
        if (rows.isEmpty()) {
            return MessageTelemetrySummary(
                messageId = messageId,
                requestCount = 0,
                providerLabel = null,
                modelLabel = null,
                totalCostUsd = null,
                costStatus = TelemetryCostStatus.UNAVAILABLE,
                averageTtftMs = null,
                averageOutputTokensPerSecond = null,
                totalInputTokens = null,
                totalInputTokensNormalized = null,
                billingInputTokensNormalized = null,
                totalOutputTokens = null,
                totalReasoningTokens = null,
                totalCacheReadInputTokens = null,
                peakCacheReadInputTokens = null,
                totalCacheWriteInputTokens = null,
                peakCacheWriteInputTokens = null,
                cacheHitRatePercent = null,
                requestRows = emptyList(),
            )
        }
        val costRows = rows.filter { it.costUsd != null }
        val totalCost =
            costRows
                .mapNotNull { it.costUsd }
                .fold(BigDecimal.ZERO) { acc, value -> acc + value }
                .takeIf { costRows.isNotEmpty() }
        return MessageTelemetrySummary(
            messageId = messageId,
            requestCount = rows.size,
            providerLabel = TelemetrySummaryBreakdown.singleProviderLabel(rows.map { it.providerLabel }),
            modelLabel = TelemetrySummaryBreakdown.singleModelLabel(rows.map { it.modelLabel }),
            totalCostUsd = totalCost,
            costStatus = TelemetrySummaryMetrics.aggregateCostStatus(rows),
            averageTtftMs = TelemetrySummaryMetrics.averageTtft(rows),
            averageOutputTokensPerSecond = TelemetrySummaryMetrics.weightedOutputSpeed(rows),
            totalInputTokens = TelemetrySummaryMetrics.sumOrNull(rows) { it.inputTokens },
            totalInputTokensNormalized = TelemetryInputTokenMetrics.peakNormalizedInputTokens(rows),
            billingInputTokensNormalized = TelemetryInputTokenMetrics.sumNormalizedInputTokens(rows),
            totalOutputTokens = TelemetrySummaryMetrics.sumOrNull(rows) { it.outputTokens },
            totalReasoningTokens = TelemetrySummaryMetrics.sumOrNull(rows) { it.reasoningTokens },
            totalCacheReadInputTokens = TelemetryInputTokenMetrics.sumCacheReadInputTokens(rows),
            peakCacheReadInputTokens = TelemetryInputTokenMetrics.peakAlignedCacheReadInputTokens(rows),
            totalCacheWriteInputTokens = TelemetryInputTokenMetrics.sumCacheWriteInputTokens(rows),
            peakCacheWriteInputTokens = TelemetryInputTokenMetrics.peakAlignedCacheWriteInputTokens(rows),
            cacheHitRatePercent = cacheHitRate(rows),
            requestRows = rows,
        )
    }

    fun buildChatSummary(
        chatId: ChatId,
        rows: List<TurnTelemetry>,
        assistantTurnCount: Int = rows.map { it.messageId }.distinct().size,
    ): ChatTelemetrySummary {
        val messageIds = rows.map { it.messageId }.distinct()
        val costSum =
            rows
                .mapNotNull { it.costUsd }
                .fold(BigDecimal.ZERO) { acc, value -> acc + value }
        return ChatTelemetrySummary(
            chatId = chatId,
            turnCount = assistantTurnCount,
            telemetryBackedTurnCount = messageIds.size,
            missingTelemetryTurnCount = (assistantTurnCount - messageIds.size).coerceAtLeast(0),
            totalCostUsd = costSum,
            averageTtftMs = TelemetrySummaryMetrics.averageTtft(rows),
            averageOutputTokensPerSecond = TelemetrySummaryMetrics.weightedOutputSpeed(rows),
            totalInputTokens = rows.mapNotNull { it.inputTokens }.sum(),
            peakInputTokensNormalized = TelemetryInputTokenMetrics.sumOfPerMessagePeakNormalizedInput(rows),
            totalInputTokensNormalized = TelemetryInputTokenMetrics.sumNormalizedInputTokens(rows) ?: 0,
            totalOutputTokens = rows.mapNotNull { it.outputTokens }.sum(),
            totalReasoningTokens = rows.mapNotNull { it.reasoningTokens }.sum(),
            peakCacheReadInputTokens = TelemetryInputTokenMetrics.sumOfPerMessagePeakAlignedCacheRead(rows),
            totalCacheReadInputTokens = rows.mapNotNull { it.cacheReadInputTokens }.sum(),
            peakCacheWriteInputTokens = TelemetryInputTokenMetrics.sumOfPerMessagePeakAlignedCacheWrite(rows),
            totalCacheWriteInputTokens =
                rows.mapNotNull { it.cacheWriteInputTokens ?: it.cacheCreationInputTokens }.sum(),
            cacheHitRatePercent = cacheHitRate(rows),
            providerBreakdown = TelemetrySummaryBreakdown.providerBreakdown(rows),
            modelBreakdown = TelemetrySummaryBreakdown.modelBreakdown(rows),
            rows = rows,
        )
    }

    fun buildUsageSpendSummary(
        period: UsagePeriod,
        rows: List<TurnTelemetry>,
        now: Instant,
        zoneId: ZoneId,
    ): UsageSpendSummary {
        val filtered = TelemetrySummaryPeriod.filterByPeriod(rows, period, now, zoneId)
        val costRows = filtered.filter { it.costUsd != null }
        val totalCost =
            costRows
                .mapNotNull { it.costUsd }
                .fold(BigDecimal.ZERO) { acc, value -> acc + value }
        val messageIds = filtered.map { it.messageId }.distinct()
        val missingCostTurnCount =
            messageIds.count { messageId ->
                filtered.filter { it.messageId == messageId }.none { it.costUsd != null }
            }
        val kindByLabel = filtered.groupBy({ it.providerLabel }, { it.sourceKind })
        return UsageSpendSummary(
            period = period,
            periodStartUtcMs = TelemetrySummaryPeriod.startMs(period, now, zoneId),
            periodEndUtcMs = TelemetrySummaryPeriod.endMs(period, now, zoneId),
            totalCostUsd = totalCost,
            telemetryBackedTurnCount = messageIds.size,
            missingCostTurnCount = missingCostTurnCount,
            providerBreakdown =
                TelemetrySummaryBreakdown.providerBreakdown(filtered).map { row ->
                    // Provider labels are kind-disjoint, so a group is LOCAL only when every row is LOCAL.
                    val sourceKind =
                        if (kindByLabel[row.providerLabel].orEmpty().all { it == TelemetrySourceKind.LOCAL }) {
                            TelemetrySourceKind.LOCAL
                        } else {
                            TelemetrySourceKind.REMOTE
                        }
                    ProviderUsageSpendRow(
                        providerLabel = row.providerLabel,
                        totalCostUsd = row.totalCostUsd,
                        turnCount = row.turnCount,
                        requestCount = row.requestCount,
                        totalTokens = row.totalTokens,
                        sourceKind = sourceKind,
                    )
                },
        )
    }

    /**
     * Denominator for cache-hit %.
     * OpenAI/Google report [TurnTelemetry.inputTokens] as total prompt tokens (cache read is a subset).
     * Anthropic reports non-cached [TurnTelemetry.inputTokens] separately from [TurnTelemetry.cacheReadInputTokens].
     */
    internal fun inputDenominatorForCacheHitRate(row: TurnTelemetry): Int? {
        val input = row.inputTokens ?: return null
        val cacheRead = row.cacheReadInputTokens ?: 0
        return if (row.providerKey.reportsCacheExclusiveInput) {
            input + cacheRead + (row.cacheCreationInputTokens ?: 0)
        } else {
            input
        }
    }

    /**
     * Provider-normalized total prompt tokens for a single row.
     *
     * OpenAI/Google/xAI/OpenRouter report [TurnTelemetry.inputTokens] as the full prompt size, with
     * [TurnTelemetry.cacheReadInputTokens] a subset of it. Anthropic reports [TurnTelemetry.inputTokens]
     * as the non-cached portion only; cache read and cache creation are billed/counted separately.
     *
     * For display we want one comparable "Input tokens" figure across providers, so for Anthropic we add
     * cache read + cache creation back into the raw input value. Returns `null` when the provider did not
     * report input tokens at all.
     */
    fun normalizedInputTokens(row: TurnTelemetry): Int? {
        val input = row.inputTokens ?: return null
        return if (row.providerKey.reportsCacheExclusiveInput) {
            input + (row.cacheReadInputTokens ?: 0) + (row.cacheCreationInputTokens ?: 0)
        } else {
            input
        }
    }

    private fun cacheHitRate(rows: List<TurnTelemetry>): Double? {
        var inputDenominatorTotal = 0
        var cacheReadTotal = 0
        var hasInput = false
        rows.forEach { row ->
            val denominator = inputDenominatorForCacheHitRate(row) ?: return@forEach
            hasInput = true
            inputDenominatorTotal += denominator
            cacheReadTotal += row.cacheReadInputTokens ?: 0
        }
        if (!hasInput || inputDenominatorTotal == 0) return null
        return (cacheReadTotal.toDouble() / inputDenominatorTotal.toDouble() * 100.0)
            .toBigDecimal()
            .setScale(1, RoundingMode.HALF_UP)
            .toDouble()
    }

}
