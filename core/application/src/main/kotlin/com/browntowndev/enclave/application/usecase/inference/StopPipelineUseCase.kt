package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.PipelineExecutorPort
import javax.inject.Inject

/** Thin boundary over [PipelineExecutorPort.stopPipeline] (ENC-651). */
open class StopPipelineUseCase
    @Inject
    constructor(
        private val pipelineExecutor: PipelineExecutorPort,
    ) {
        open suspend fun stopPipeline(pipelineId: String) = pipelineExecutor.stopPipeline(pipelineId)
    }
