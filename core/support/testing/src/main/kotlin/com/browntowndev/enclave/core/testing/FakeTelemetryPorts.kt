package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.CrashCollectionConsentPort
import com.browntowndev.enclave.application.port.telemetry.OperationOutcomePass
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.crashboundary.CrashBoundary
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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

    override suspend fun emitOperationOutcome(
        outcome: OperationOutcome,
        pass: OperationOutcomePass,
    ) {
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

/** Mutable preset [TelemetryCorrelationProviderPort] fake (ENC-840). */
class FakeTelemetryCorrelationProvider(
    var context: TelemetryCorrelationContext =
        TelemetryCorrelationContext(
            sessionId = "test-session-id",
            installIdHash = "test-install-hash",
            appVersion = "test-version",
        ),
) : TelemetryCorrelationProviderPort {
    override fun correlationContext(): TelemetryCorrelationContext = context
}

/** Toggleable [AutomaticErrorTrackingGatePort] fake (ENC-28). */
class FakeAutomaticErrorTrackingGate(
    enabled: Boolean = true,
) : AutomaticErrorTrackingGatePort {
    private val enabledState = MutableStateFlow(enabled)

    var enabled: Boolean
        get() = enabledState.value
        set(value) {
            enabledState.value = value
        }

    override val isEnabledFlow: StateFlow<Boolean> = enabledState.asStateFlow()

    override fun isAutomaticErrorTrackingEnabled(): Boolean = enabled
}

/** Recording [TelemetryUploadSchedulerPort] fake (ENC-786). */
class FakeTelemetryUploadSchedulerPort : TelemetryUploadSchedulerPort {
    var scheduleCallCount = 0
        private set
    var cancelCallCount = 0
        private set
    var triggerImmediateUploadCallCount = 0
        private set

    override fun schedule() {
        scheduleCallCount++
    }

    override fun cancel() {
        cancelCallCount++
    }

    override fun triggerImmediateUpload() {
        triggerImmediateUploadCallCount++
    }
}

/** Recording [Telemetry] facade fake (ENC-1283). */
class FakeTelemetry : Telemetry {
    val emittedEvents = mutableListOf<TelemetryEvent>()
    val tracedSpans = mutableListOf<TraceSpan>()
    var emitFailure: Throwable? = null

    val emittedInferenceOutcomes: List<InferenceOutcome>
        get() = emittedEvents.filterIsInstance<InferenceOutcome>()

    val emittedToolOutcomes: List<ToolOutcome>
        get() = emittedEvents.filterIsInstance<ToolOutcome>()

    val emittedOperationOutcomes: List<OperationOutcome>
        get() = emittedEvents.filterIsInstance<OperationOutcome>()

    val emittedProviderMetrics: List<ProviderMetric>
        get() = emittedEvents.filterIsInstance<ProviderMetric>()

    override suspend fun emit(event: TelemetryEvent) {
        emitFailure?.let { throw it }
        emittedEvents += event
    }

    override suspend fun <T> trace(
        span: TraceSpan,
        block: suspend () -> T,
    ): T {
        tracedSpans += span
        return block()
    }

    /** Fails when any non-operation telemetry event was emitted. */
    fun assertNoEventsExceptOperationOutcomes() {
        val unexpected = emittedEvents.filterNot { it is OperationOutcome }
        check(unexpected.isEmpty()) {
            "Expected no non-operation telemetry events, got inference=${emittedInferenceOutcomes.size} " +
                "tool=${emittedToolOutcomes.size} providerMetric=${emittedProviderMetrics.size} " +
                "other=${unexpected.count { it !is InferenceOutcome && it !is ToolOutcome && it !is ProviderMetric }}"
        }
    }
}

/** Recording [CrashBoundary] fake (ENC-1283). */
class FakeCrashBoundary : CrashBoundary {
    val recordedFailures = mutableListOf<UnexpectedFailure>()

    override fun recordUnexpected(failure: UnexpectedFailure) {
        recordedFailures += failure
    }
}

/** Recording [CrashCollectionConsentPort] fake (ENC-1286). */
class FakeCrashCollectionConsentPort : CrashCollectionConsentPort {
    val enabledCalls = mutableListOf<Boolean>()
    var failureToThrow: Throwable? = null

    override fun setCrashCollectionEnabled(enabled: Boolean) {
        failureToThrow?.let { throw it }
        enabledCalls += enabled
    }

    fun clear() {
        enabledCalls.clear()
        failureToThrow = null
    }
}
