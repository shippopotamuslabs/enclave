package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.application.port.telemetry.OperationOutcomePass
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome

/**
 * Module-local recording fake for [EmitOperationOutcomeUseCaseTest] only.
 * Single-use by design: the gate test must not pull in
 * `:core:support:testing` (which api-depends on `:core:application`,
 * which api-depends on this gate module), so only the recording behavior
 * that test asserts on is mirrored here; the other port methods are no-ops.
 */
class RecordingTelemetryEventPort : TelemetryEventPort {
    val emittedOperationOutcomes = mutableListOf<OperationOutcome>()

    override suspend fun emitInferenceOutcome(outcome: InferenceOutcome) = Unit

    override suspend fun emitToolOutcome(outcome: ToolOutcome) = Unit

    override suspend fun emitOperationOutcome(
        outcome: OperationOutcome,
        pass: OperationOutcomePass,
    ) {
        emittedOperationOutcomes += outcome
    }

    override suspend fun emitProviderMetric(metric: ProviderMetric) = Unit
}
