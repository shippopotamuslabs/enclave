package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.inference.ToolExecutionEvent
import kotlinx.coroutines.flow.Flow

/**
 * Port for broadcasting and observing tool execution events.
 */
interface ToolExecutionEventPort {
    /**
     * Observable stream of tool execution events.
     */
    val events: Flow<ToolExecutionEvent>
}
