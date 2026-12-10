package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.telemetry.ChatTelemetrySummary
import com.browntowndev.enclave.application.port.repository.InferenceTelemetryPort
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObserveChatTelemetryUseCase
    @Inject
    constructor(
        private val repository: InferenceTelemetryPort,
    ) {
        operator fun invoke(chatId: ChatId): Flow<ChatTelemetrySummary> = repository.observeChatTelemetry(chatId)
    }
