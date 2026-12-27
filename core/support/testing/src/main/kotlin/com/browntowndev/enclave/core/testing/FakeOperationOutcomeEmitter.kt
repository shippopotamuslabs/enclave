package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.util.Clock

/**
 * Shared test factory for [OperationOutcomeEmitter] (ENC-1168): wires the
 * production emitter around a fake telemetry port. Pass the site's own
 * [loggingPort] when a test asserts on its recorded warnings; otherwise a
 * throwaway [FakeLoggingPort] is used.
 */
fun fakeOperationOutcomeEmitter(
    telemetryPort: TelemetryEventPort,
    clock: Clock,
    loggingPort: LoggingPort = FakeLoggingPort(),
): OperationOutcomeEmitter =
    OperationOutcomeEmitter(
        emitOperationOutcomeUseCase = EmitOperationOutcomeUseCase(telemetryPort),
        clock = clock,
        loggingPort = loggingPort,
    )
