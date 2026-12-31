package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.TelemetryTraceElement
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.TelemetryTraceStamp
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.withTraceStamp
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetryAppVersion
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TelemetryInstallIdHash
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySessionId
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import com.browntowndev.enclave.domain.model.telemetry.outcomeFailureReason
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Concrete Room-backed implementation of the unified [Telemetry] facade (ENC-1286).
 *
 * Enforces the automatic-error-tracking consent gate, stamps persist-time
 * correlation context on [OperationOutcome] records (ENC-840), caps the outbox
 * at [MAX_ROWS] via [EVICTION_BATCH] eviction, and triggers immediate upload
 * scheduling when available. [trace] (ENC-1294) starts a typed span through
 * [spanRecorder] under the same consent gate and installs a
 * [TelemetryTraceElement] so nested [emit] calls stamp `trace_id`/`span_id`
 * onto their outbox rows for Tempo/Loki correlation.
 */
@Singleton
class TelemetryImpl
    @Inject
    constructor(
        private val dao: TelemetryEventDao,
        private val errorTrackingGate: AutomaticErrorTrackingGatePort,
        private val correlationProvider: TelemetryCorrelationProviderPort,
        private val telemetryUploadScheduler: TelemetryUploadSchedulerPort? = null,
        private val spanRecorder: TelemetrySpanRecorder,
    ) : Telemetry {
        override suspend fun emit(event: TelemetryEvent) {
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return
            }
            val entity =
                when (event) {
                    is InferenceOutcome -> event.toEntity()
                    is ToolOutcome -> event.toEntity()
                    is OperationOutcome -> stampOperationOutcome(event).toEntity()
                    is ProviderMetric -> event.toEntity()
                    is DecisionTraceOutcome -> event.toEntity()
                }
            val stamped =
                currentCoroutineContext()[TelemetryTraceElement]?.let { element ->
                    entity.withTraceStamp(TelemetryTraceStamp(traceId = element.traceId, spanId = element.spanId))
                } ?: entity
            persist(stamped)
        }

        override suspend fun <T> trace(
            span: TraceSpan,
            block: suspend () -> T,
        ): T {
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled()) {
                return block()
            }
            val parentElement = currentCoroutineContext()[TelemetryTraceElement]
            val parent =
                parentElement?.let { TelemetryTraceParent(traceId = it.traceId, spanId = it.spanId) }
            val started =
                try {
                    spanRecorder.start(span = span, parent = parent)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    logTraceFailure("start", error)
                    null
                } ?: return block()
            // A no-op tracer (SDK never registered) yields all-zero ids;
            // never install or stamp those: unrelated rows would falsely
            // correlate under one bogus trace.
            val element =
                if (started.traceId.isUsableId(TRACE_ID_LENGTH) && started.spanId.isUsableId(SPAN_ID_LENGTH)) {
                    TelemetryTraceElement(traceId = started.traceId, spanId = started.spanId) { reason ->
                        guardSpanCall("markFailure") { started.markFailure(reason) }
                    }
                } else {
                    null
                }
            try {
                val result = if (element != null) withContext(element) { block() } else block()
                guardSpanCall("end") { started.end() }
                return result
            } catch (error: CancellationException) {
                guardSpanCall("endCancelled") { started.endCancelled() }
                throw error
            } catch (error: Throwable) {
                guardSpanCall("markFailure") { started.markFailure(error.outcomeFailureReason()) }
                guardSpanCall("end") { started.end() }
                throw error
            }
        }

        private fun String.isUsableId(expectedLength: Int): Boolean =
            length == expectedLength && all { it in '0'..'9' || it in 'a'..'f' } && any { it != '0' }

        private fun guardSpanCall(action: String, call: () -> Unit) {
            try {
                call()
            } catch (error: CancellationException) {
                throw error
            } catch (failure: Throwable) {
                logTraceFailure(action, failure)
            }
        }

        private fun logTraceFailure(
            action: String,
            error: Throwable,
        ) {
            DebugLog.w(
                TAG,
                "Telemetry span $action failed: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
            )
        }

        private suspend fun stampOperationOutcome(outcome: OperationOutcome): OperationOutcome {
            // ENC-840: capture correlation at persist time so a batch uploaded
            // in a later launch keeps the originating session/install values;
            // the emitter falls back to the live context for legacy rows.
            val correlation = suspendRunCatching { correlationProvider.correlationContext() }.getOrNull()
            return if (correlation != null) {
                outcome.copy(
                    sessionId = TelemetrySessionId(correlation.sessionId),
                    installIdHash = TelemetryInstallIdHash(correlation.installIdHash),
                    appVersion = TelemetryAppVersion(correlation.appVersion),
                )
            } else {
                outcome
            }
        }

        private suspend fun persist(entity: TelemetryEventEntity) {
            suspendRunCatching {
                dao.insert(entity)
                val count = dao.getCount()
                if (count > MAX_ROWS) {
                    dao.evictOldest(EVICTION_BATCH)
                }
                telemetryUploadScheduler?.triggerImmediateUpload()
            }.onFailure { error ->
                DebugLog.w(
                    TAG,
                    "Failed to persist telemetry event: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
                )
            }
        }

        companion object {
            private const val TAG = "TelemetryImpl"
            internal const val MAX_ROWS = 50_000
            internal const val EVICTION_BATCH = 1_000

            // OTel id widths: trace id 32 lowercase hex chars, span id 16.
            private const val TRACE_ID_LENGTH = 32
            private const val SPAN_ID_LENGTH = 16
        }
    }
