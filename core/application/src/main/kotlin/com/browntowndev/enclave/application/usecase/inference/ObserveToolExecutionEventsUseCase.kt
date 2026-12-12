package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.domain.model.inference.ToolExecutionEvent
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** Thin boundary over the tool-execution event stream (ENC-651). */
open class ObserveToolExecutionEventsUseCase
    @Inject
    constructor(
        private val toolExecutionEventPort: ToolExecutionEventPort,
    ) {
        open val events: Flow<ToolExecutionEvent> get() = toolExecutionEventPort.events
    }
