package com.browntowndev.enclave.application.port.telemetry

/**
 * Pass token for [TelemetryEventPort.emitOperationOutcome] (ENC-1173).
 * Only `EmitOperationOutcomeUseCase` may construct it (single internal
 * constructor, minted per invoke inside `:core:telemetry-gate`); the
 * port implementation ignores it — the seal is by construction, not a
 * runtime check.
 */
class OperationOutcomePass internal constructor()
