package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.telemetry.ExceptionRecord
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort

/** Recording [TelemetryEventPort] fake (ENC-28). */
class FakeTelemetryEventPort : TelemetryEventPort {
    val emittedExceptions = mutableListOf<ExceptionRecord>()
    val emittedInferenceOutcomes = mutableListOf<InferenceOutcome>()
    val emittedToolOutcomes = mutableListOf<ToolOutcome>()
    val emittedProviderMetrics = mutableListOf<ProviderMetric>()

    /** When set, every emit throws this (ENC-315 silent-degradation tests). */
    var emitFailure: Throwable? = null

    override suspend fun emitInferenceOutcome(outcome: InferenceOutcome) {
        emitFailure?.let { throw it }
        emittedInferenceOutcomes += outcome
    }

    override suspend fun emitToolOutcome(outcome: ToolOutcome) {
        emitFailure?.let { throw it }
        emittedToolOutcomes += outcome
    }

    override suspend fun emitException(record: ExceptionRecord) {
        emitFailure?.let { throw it }
        emittedExceptions += record
    }

    override suspend fun emitProviderMetric(metric: ProviderMetric) {
        emitFailure?.let { throw it }
        emittedProviderMetrics += metric
    }
}

/** Toggleable [AutomaticErrorTrackingGate] fake (ENC-28). */
class FakeAutomaticErrorTrackingGate(
    var enabled: Boolean = true,
) : AutomaticErrorTrackingGate {
    override fun isAutomaticErrorTrackingEnabled(): Boolean = enabled
}
