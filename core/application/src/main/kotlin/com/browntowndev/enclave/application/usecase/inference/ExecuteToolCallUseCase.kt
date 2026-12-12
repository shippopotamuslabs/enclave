package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import javax.inject.Inject

/** Thin boundary over [ToolExecutorPort.execute] (ENC-651). */
open class ExecuteToolCallUseCase
    @Inject
    constructor(
        private val toolExecutor: ToolExecutorPort,
    ) {
        open suspend fun execute(request: ToolCallRequest): ToolExecutionResult = toolExecutor.execute(request)
    }
