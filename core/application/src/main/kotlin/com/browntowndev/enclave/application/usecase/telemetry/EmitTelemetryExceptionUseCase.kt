package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.ExceptionRecord
import javax.inject.Inject

/** Thin boundary over persisted telemetry exception records (ENC-651). */
open class EmitTelemetryExceptionUseCase
    @Inject
    constructor(
        private val telemetryEventPort: TelemetryEventPort,
    ) {
        open suspend fun emitException(record: ExceptionRecord) = telemetryEventPort.emitException(record)
    }
