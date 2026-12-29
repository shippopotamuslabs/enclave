package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.application.port.telemetry.OperationOutcomePass
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import javax.inject.Inject

/**
 * Forwards a caller-built [OperationOutcome] to the telemetry port
 * (ENC-843). The emission decision — when, which operation, success or
 * failure — stays at the outer feature/infra boundary that owns the
 * operation; this use case only gives presentation coordinators the
 * sanctioned use-case dependency shape (no direct port injection) and
 * makes no classification or logging decision of its own.
 *
 * ENC-1286: `:core:application` depends on `:core:telemetry-gate`, so this use
 * case cannot reference the unified `Telemetry` facade directly without a
 * circular dependency; in production, `TelemetryEventPort` is bound to
 * `TelemetryEventRepositoryImpl`, which delegates straight to `TelemetryImpl.emit`.
 */
class EmitOperationOutcomeUseCase
    @Inject
    constructor(
        private val telemetryEventPort: TelemetryEventPort,
    ) {
        suspend operator fun invoke(outcome: OperationOutcome) {
            telemetryEventPort.emitOperationOutcome(outcome, OperationOutcomePass())
        }
    }
