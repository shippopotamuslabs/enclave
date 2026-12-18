package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySummaryMerger
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import com.browntowndev.enclave.application.usecase.telemetry.ObserveChatTelemetryUseCase
import com.browntowndev.enclave.application.usecase.telemetry.ObserveMessageTelemetryUseCase
import com.browntowndev.enclave.feature.chat.stats.ChatStatsSheetUiState
import com.browntowndev.enclave.feature.chat.stats.ChatTelemetryUiMapper
import com.browntowndev.enclave.feature.chat.stats.ResponseStatsSheetUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Pure presentation controller (ENC-525 classification): telemetry sheet state over Observe*TelemetryUseCases plus UI mapping. */
class ChatTelemetryCoordinator
    @Inject
    constructor(
        private val observeMessageTelemetryUseCase: ObserveMessageTelemetryUseCase,
        private val observeChatTelemetryUseCase: ObserveChatTelemetryUseCase,
        private val mapper: ChatTelemetryUiMapper,
    ) {
        private val _responseStatsSheet = MutableStateFlow(ResponseStatsSheetUiState())
        val responseStatsSheet: StateFlow<ResponseStatsSheetUiState> = _responseStatsSheet.asStateFlow()

        private val _chatStatsSheet = MutableStateFlow(ChatStatsSheetUiState())
        val chatStatsSheet: StateFlow<ChatStatsSheetUiState> = _chatStatsSheet.asStateFlow()

        private var responseStatsJob: Job? = null
        private var chatStatsJob: Job? = null

        fun onResponseStatsClick(
            messageId: MessageId,
            inMemoryTelemetryRows: List<TurnTelemetry> = emptyList(),
            scope: CoroutineScope,
        ) {
            responseStatsJob?.cancel()
            responseStatsJob =
                observeMessageTelemetryUseCase(messageId)
                    .onEach { persisted ->
                        val summary =
                            TelemetrySummaryMerger.mergeMessageSummary(
                                persisted = persisted,
                                messageId = messageId,
                                inMemoryRows = inMemoryTelemetryRows,
                            )
                        _responseStatsSheet.value =
                            mapper.mapResponseStats(summary).copy(
                                isVisible = true,
                                messageId = messageId.value,
                            )
                    }.launchIn(scope)
        }

        fun onChatStatsClick(
            chatId: ChatId,
            inMemoryTelemetryRows: List<TurnTelemetry> = emptyList(),
            scope: CoroutineScope,
        ) {
            chatStatsJob?.cancel()
            chatStatsJob =
                observeChatTelemetryUseCase(chatId)
                    .onEach { summary ->
                        val mergedSummary =
                            TelemetrySummaryMerger.mergeChatSummary(
                                persisted = summary,
                                inMemoryRows = inMemoryTelemetryRows,
                            )
                        _chatStatsSheet.value = mapper.mapChatStats(mergedSummary).copy(isVisible = true)
                    }.launchIn(scope)
        }

        fun dismissResponseStats() {
            responseStatsJob?.cancel()
            _responseStatsSheet.update { it.copy(isVisible = false) }
        }

        fun dismissChatStats() {
            chatStatsJob?.cancel()
            _chatStatsSheet.update { it.copy(isVisible = false) }
        }
    }
