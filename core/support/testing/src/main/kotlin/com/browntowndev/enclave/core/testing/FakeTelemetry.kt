package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.CrashCollectionConsentPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.TelemetryTraceElement
import com.browntowndev.enclave.core.crashboundary.CrashBoundary
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.application.port.telemetry.DecisionTracingVerbosePort
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OutcomeFailureReason
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Recording [Telemetry] facade fake. */
class FakeTelemetry : Telemetry {
    val emittedEvents = mutableListOf<TelemetryEvent>()
    val tracedSpans = mutableListOf<TraceSpan>()
    val markedTraceFailures = mutableListOf<OutcomeFailureReason>()
    var emitFailure: Throwable? = null

    companion object {
        const val FAKE_TRACE_ID = "00000000000000000000000000000001"
        const val FAKE_SPAN_ID = "0000000000000002"
    }

    val emittedInferenceOutcomes: List<InferenceOutcome>
        get() = emittedEvents.filterIsInstance<InferenceOutcome>()

    val emittedToolOutcomes: List<ToolOutcome>
        get() = emittedEvents.filterIsInstance<ToolOutcome>()

    val emittedOperationOutcomes: List<OperationOutcome>
        get() = emittedEvents.filterIsInstance<OperationOutcome>()

    val emittedProviderMetrics: List<ProviderMetric>
        get() = emittedEvents.filterIsInstance<ProviderMetric>()

    val emittedDecisionTraceOutcomes: List<DecisionTraceOutcome>
        get() = emittedEvents.filterIsInstance<DecisionTraceOutcome>()

    override suspend fun emit(event: TelemetryEvent) {
        emitFailure?.let { throw it }
        emittedEvents += event
    }

    override suspend fun <T> trace(
        span: TraceSpan,
        block: suspend () -> T,
    ): T {
        tracedSpans += span
        val element =
            TelemetryTraceElement(traceId = FAKE_TRACE_ID, spanId = FAKE_SPAN_ID) { reason ->
                markedTraceFailures += reason
            }
        return withContext(element) { block() }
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

/** Recording [CrashBoundary] fake. */
class FakeCrashBoundary : CrashBoundary {
    val recordedFailures = mutableListOf<UnexpectedFailure>()

    override fun recordUnexpected(failure: UnexpectedFailure) {
        recordedFailures += failure
    }
}

/** Recording [CrashCollectionConsentPort] fake. */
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

/** Mutable preset [TelemetryCorrelationProviderPort] fake. */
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

/** Toggleable [AutomaticErrorTrackingGatePort] fake. */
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

/** Recording [TelemetryUploadSchedulerPort] fake. */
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

/** Mutable [DecisionTracingVerbosePort] fake (ENC-1354); defaults to verbose off. */
class FakeDecisionTracingVerbosePort(
    var enabled: Boolean = false,
) : DecisionTracingVerbosePort {
    override fun isVerboseEnabled(): Boolean = enabled
}
