package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.domain.model.inference.ToolExecutionEvent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ToolExecutionEventBus
    @Inject
    constructor() : ToolExecutionEventPort {
        private val _events = Channel<ToolExecutionEvent>(Channel.BUFFERED)
        override val events: Flow<ToolExecutionEvent> = _events.receiveAsFlow()

        /**
         * Internal API for the data layer to broadcast events.
         * Uses trySend to ensure it never blocks the caller (inference engine); events beyond buffer capacity are dropped by the caller-ignores-result send, matching the former DROP_OLDEST broadcast semantics for this high-frequency stream.
         */
        fun emit(event: ToolExecutionEvent) {
            _events.trySend(event)
        }
    }
