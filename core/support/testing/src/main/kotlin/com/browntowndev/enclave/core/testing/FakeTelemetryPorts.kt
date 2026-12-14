package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.application.port.telemetry.ExceptionalFailurePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProvider
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort

/** Recording [TelemetryEventPort] fake (ENC-28). */
class FakeTelemetryEventPort : TelemetryEventPort {
    val emittedInferenceOutcomes = mutableListOf<InferenceOutcome>()
    val emittedToolOutcomes = mutableListOf<ToolOutcome>()
    val emittedOperationOutcomes = mutableListOf<OperationOutcome>()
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

    override suspend fun emitOperationOutcome(outcome: OperationOutcome) {
        emitFailure?.let { throw it }
        emittedOperationOutcomes += outcome
    }

    override suspend fun emitProviderMetric(metric: ProviderMetric) {
        emitFailure?.let { throw it }
        emittedProviderMetrics += metric
    }

    /** Fails when any emitted list is non-empty (ENC-281 tripwire assertions). */
    fun assertNoEvents() {
        check(
            emittedInferenceOutcomes.isEmpty() &&
                emittedToolOutcomes.isEmpty() &&
                emittedOperationOutcomes.isEmpty() &&
                emittedProviderMetrics.isEmpty(),
        ) {
            "Expected no telemetry events, got inference=${emittedInferenceOutcomes.size} " +
                "tool=${emittedToolOutcomes.size} operation=${emittedOperationOutcomes.size} " +
                "providerMetric=${emittedProviderMetrics.size}"
        }
    }

    /**
     * Fails when any non-operation list is non-empty; for tests that
     * assert exactly one operation outcome was emitted (ENC-281).
     */
    fun assertNoEventsExceptOperationOutcomes() {
        check(
            emittedInferenceOutcomes.isEmpty() &&
                emittedToolOutcomes.isEmpty() &&
                emittedProviderMetrics.isEmpty(),
        ) {
            "Expected no non-operation telemetry events, got inference=${emittedInferenceOutcomes.size} " +
                "tool=${emittedToolOutcomes.size} providerMetric=${emittedProviderMetrics.size}"
        }
    }
}

/** Mutable preset [TelemetryCorrelationProvider] fake (ENC-840). */
class FakeTelemetryCorrelationProvider(
    var context: TelemetryCorrelationContext =
        TelemetryCorrelationContext(
            sessionId = "test-session-id",
            installIdHash = "test-install-hash",
            appVersion = "test-version",
        ),
) : TelemetryCorrelationProvider {
    override fun correlationContext(): TelemetryCorrelationContext = context
}

/** Recording [ExceptionalFailurePort] fake (ENC-281). */
class FakeExceptionalFailurePort : ExceptionalFailurePort {
    data class RecordedFailure(
        val tag: String,
        val message: String,
        val throwable: Throwable,
    )

    val recordedFailures = mutableListOf<RecordedFailure>()
    val trackingEnabledCalls = mutableListOf<Boolean>()

    override fun recordExceptionalFailure(
        tag: String,
        message: String,
        throwable: Throwable,
    ) {
        recordedFailures += RecordedFailure(tag, message, throwable)
    }

    override fun setExceptionalTrackingEnabled(enabled: Boolean) {
        trackingEnabledCalls += enabled
    }
}

/** Toggleable [AutomaticErrorTrackingGate] fake (ENC-28). */
class FakeAutomaticErrorTrackingGate(
    var enabled: Boolean = true,
) : AutomaticErrorTrackingGate {
    override fun isAutomaticErrorTrackingEnabled(): Boolean = enabled
}
