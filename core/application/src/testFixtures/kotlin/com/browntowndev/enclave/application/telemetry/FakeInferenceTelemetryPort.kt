package com.browntowndev.enclave.application.telemetry

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.telemetry.ChatTelemetrySummary
import com.browntowndev.enclave.domain.model.telemetry.MessageTelemetrySummary
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySummaryBuilder
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import com.browntowndev.enclave.application.port.repository.InferenceTelemetryPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class FakeInferenceTelemetryPort(
    private val messageRows: Map<MessageId, List<TurnTelemetry>> = emptyMap(),
    private val chatRows: Map<ChatId, List<TurnTelemetry>> = emptyMap(),
    private val chatAssistantTurnCounts: Map<ChatId, Int> = emptyMap(),
    private val usageLifetime: UsageSpendSummary? = null,
    private val usageCurrentMonth: UsageSpendSummary? = null,
    private val currentDefaultProviderLabel: String = "xAI",
    private val currentDefaultModelLabel: String = "grok-4.3",
    private val mislabelBreakdownFromCurrentDefault: Boolean = false,
    private val clock: Clock = Clock.fixed(Instant.parse("2026-05-25T12:00:00Z"), ZoneId.of("UTC")),
    private val zoneId: ZoneId = ZoneId.of("America/New_York"),
) : InferenceTelemetryPort {
    /**
     * Controllable per-message summaries seeded via [seedMessage]. When a
     * message has a seeded flow, [observeMessageTelemetry] returns it so a
     * test can drive repeat emissions by setting the flow's value; unseeded
     * messages keep the original single-emission behaviour.
     */
    val messageFlows = mutableMapOf<MessageId, MutableStateFlow<MessageTelemetrySummary>>()

    /** Controllable per-chat summaries seeded via [seedChat]; see [messageFlows]. */
    val chatFlows = mutableMapOf<ChatId, MutableStateFlow<ChatTelemetrySummary>>()

    fun seedMessage(
        messageId: MessageId,
        rows: List<TurnTelemetry>,
    ): MutableStateFlow<MessageTelemetrySummary> =
        MutableStateFlow(
            TelemetrySummaryBuilder.buildMessageSummary(messageId = messageId, rows = rows),
        ).also { messageFlows[messageId] = it }

    fun seedChat(
        chatId: ChatId,
        rows: List<TurnTelemetry>,
    ): MutableStateFlow<ChatTelemetrySummary> =
        MutableStateFlow(buildChatSummary(chatId = chatId, rows = rows))
            .also { chatFlows[chatId] = it }

    override fun observeMessageTelemetry(messageId: MessageId): Flow<MessageTelemetrySummary> =
        messageFlows[messageId]
            ?: flowOf(
                TelemetrySummaryBuilder.buildMessageSummary(
                    messageId = messageId,
                    rows = messageRows[messageId].orEmpty(),
                ),
            )

    override fun observeChatTelemetry(chatId: ChatId): Flow<ChatTelemetrySummary> =
        chatFlows[chatId] ?: flowOf(buildChatSummary(chatId = chatId, rows = chatRows[chatId].orEmpty()))

    private fun buildChatSummary(
        chatId: ChatId,
        rows: List<TurnTelemetry>,
    ): ChatTelemetrySummary =
        if (mislabelBreakdownFromCurrentDefault) {
            TelemetrySummaryBuilder.buildChatSummary(chatId = chatId, rows = emptyList()).copy(
                providerBreakdown =
                    listOf(
                        com.browntowndev.enclave.domain.model.telemetry.ProviderTelemetryBreakdown(
                            providerLabel = currentDefaultProviderLabel,
                            totalCostUsd = rows.mapNotNull { it.costUsd }.fold(java.math.BigDecimal.ZERO) { a, b -> a + b },
                            turnCount = rows.map { it.messageId }.distinct().size,
                            requestCount = rows.size,
                            totalTokens =
                                rows.sumOf {
                                    (TelemetrySummaryBuilder.normalizedInputTokens(it) ?: 0) + (it.outputTokens ?: 0)
                                },
                        ),
                    ),
            )
        } else {
            TelemetrySummaryBuilder.buildChatSummary(
                chatId = chatId,
                rows = rows,
                assistantTurnCount = chatAssistantTurnCounts[chatId] ?: rows.map { it.messageId }.distinct().size,
            )
        }

    override fun observeUsageSpendSummary(period: UsagePeriod): Flow<UsageSpendSummary> {
        val allRows = chatRows.values.flatten().ifEmpty { messageRows.values.flatten() }
        val built =
            when (period) {
                UsagePeriod.LIFETIME ->
                    usageLifetime
                        ?: TelemetrySummaryBuilder.buildUsageSpendSummary(
                            period = period,
                            rows = allRows,
                            now = clock.instant(),
                            zoneId = zoneId,
                        )
                UsagePeriod.CURRENT_MONTH ->
                    usageCurrentMonth
                        ?: TelemetrySummaryBuilder.buildUsageSpendSummary(
                            period = period,
                            rows = allRows,
                            now = clock.instant(),
                            zoneId = zoneId,
                        )
            }
        return flowOf(built)
    }
}
