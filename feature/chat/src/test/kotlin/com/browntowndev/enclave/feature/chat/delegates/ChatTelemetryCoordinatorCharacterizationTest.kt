package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.telemetry.FakeInferenceTelemetryPort
import com.browntowndev.enclave.application.usecase.telemetry.ObserveChatTelemetryUseCase
import com.browntowndev.enclave.application.usecase.telemetry.ObserveMessageTelemetryUseCase
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySummaryBuilder
import com.browntowndev.enclave.domain.telemetry.TelemetryTestFixtures
import com.browntowndev.enclave.feature.chat.stats.ChatTelemetryUiMapper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * ENC-896 characterization pins for [ChatTelemetryCoordinator]'s manual
 * collects, written before converting them to `onEach`/`launchIn`
 * pipelines. The existing suite uses single-emission `flowOf` sources, so
 * these pins cover what it is silent on: repeat emissions update the sheet
 * in order, a second click cancels the first click's subscription (late
 * emissions from it never overwrite the new sheet), and dismiss cancels
 * the subscription (later emissions never re-show the sheet).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Tag("characterization")
class ChatTelemetryCoordinatorCharacterizationTest {
    private fun coordinator(port: FakeInferenceTelemetryPort) =
        ChatTelemetryCoordinator(
            observeMessageTelemetryUseCase = ObserveMessageTelemetryUseCase(port),
            observeChatTelemetryUseCase = ObserveChatTelemetryUseCase(port),
            mapper = ChatTelemetryUiMapper(),
        )

    @Test
    fun `response stats sheet follows repeat emissions in order`() =
        runTest {
            val port = FakeInferenceTelemetryPort()
            val flow =
                port.seedMessage(
                    TelemetryTestFixtures.mOpenAi1,
                    listOf(TelemetryTestFixtures.telOpenAi1),
                )
            val coordinator = coordinator(port)

            coordinator.onResponseStatsClick(TelemetryTestFixtures.mOpenAi1, scope = this)
            advanceUntilIdle()
            assertEquals(
                "1000",
                coordinator.responseStatsSheet.value.metricRows.first { it.label == "Input tokens" }.value,
            )

            flow.value =
                TelemetrySummaryBuilder.buildMessageSummary(
                    TelemetryTestFixtures.mOpenAi1,
                    listOf(TelemetryTestFixtures.telOpenAi1.copy(inputTokens = 7_000)),
                )
            advanceUntilIdle()
            assertEquals(
                "7000",
                coordinator.responseStatsSheet.value.metricRows.first { it.label == "Input tokens" }.value,
            )
            assertTrue(coordinator.responseStatsSheet.value.isVisible)
            coordinator.dismissResponseStats()
        }

    @Test
    fun `second response stats click cancels the first subscription`() =
        runTest {
            val port = FakeInferenceTelemetryPort()
            val firstFlow =
                port.seedMessage(
                    TelemetryTestFixtures.mOpenAi1,
                    listOf(TelemetryTestFixtures.telOpenAi1),
                )
            port.seedMessage(
                TelemetryTestFixtures.mAnthropic1,
                listOf(TelemetryTestFixtures.telAnthropic1),
            )
            val coordinator = coordinator(port)

            coordinator.onResponseStatsClick(TelemetryTestFixtures.mOpenAi1, scope = this)
            advanceUntilIdle()
            coordinator.onResponseStatsClick(TelemetryTestFixtures.mAnthropic1, scope = this)
            advanceUntilIdle()
            assertEquals(
                TelemetryTestFixtures.mAnthropic1.value,
                coordinator.responseStatsSheet.value.messageId,
            )

            // Late emission on the cancelled first subscription must not overwrite.
            firstFlow.value =
                TelemetrySummaryBuilder.buildMessageSummary(
                    TelemetryTestFixtures.mOpenAi1,
                    listOf(TelemetryTestFixtures.telOpenAi1.copy(inputTokens = 9_999)),
                )
            advanceUntilIdle()
            assertEquals(
                TelemetryTestFixtures.mAnthropic1.value,
                coordinator.responseStatsSheet.value.messageId,
            )
            coordinator.dismissResponseStats()
        }

    @Test
    fun `dismiss cancels the subscription so later emissions never reshow the sheet`() =
        runTest {
            val port = FakeInferenceTelemetryPort()
            val flow =
                port.seedMessage(
                    TelemetryTestFixtures.mOpenAi1,
                    listOf(TelemetryTestFixtures.telOpenAi1),
                )
            val coordinator = coordinator(port)

            coordinator.onResponseStatsClick(TelemetryTestFixtures.mOpenAi1, scope = this)
            advanceUntilIdle()
            assertTrue(coordinator.responseStatsSheet.value.isVisible)

            coordinator.dismissResponseStats()
            assertFalse(coordinator.responseStatsSheet.value.isVisible)

            flow.value =
                TelemetrySummaryBuilder.buildMessageSummary(
                    TelemetryTestFixtures.mOpenAi1,
                    listOf(TelemetryTestFixtures.telOpenAi1.copy(inputTokens = 3_000)),
                )
            advanceUntilIdle()
            assertFalse(coordinator.responseStatsSheet.value.isVisible)
        }

    @Test
    fun `chat stats sheet follows repeat emissions and dismiss cancels them`() =
        runTest {
            val port = FakeInferenceTelemetryPort()
            val flow =
                port.seedChat(
                    TelemetryTestFixtures.chat1,
                    listOf(TelemetryTestFixtures.telOpenAi1),
                )
            val coordinator = coordinator(port)

            coordinator.onChatStatsClick(TelemetryTestFixtures.chat1, scope = this)
            advanceUntilIdle()
            assertEquals(
                "1000",
                coordinator.chatStatsSheet.value.summaryRows.first { it.label == "Input tokens" }.value,
            )

            flow.value =
                TelemetrySummaryBuilder.buildChatSummary(
                    TelemetryTestFixtures.chat1,
                    listOf(TelemetryTestFixtures.telOpenAi1.copy(inputTokens = 4_000)),
                )
            advanceUntilIdle()
            assertEquals(
                "4000",
                coordinator.chatStatsSheet.value.summaryRows.first { it.label == "Input tokens" }.value,
            )

            coordinator.dismissChatStats()
            flow.value =
                TelemetrySummaryBuilder.buildChatSummary(
                    TelemetryTestFixtures.chat1,
                    listOf(TelemetryTestFixtures.telOpenAi1.copy(inputTokens = 8_000)),
                )
            advanceUntilIdle()
            assertFalse(coordinator.chatStatsSheet.value.isVisible)
        }
}
