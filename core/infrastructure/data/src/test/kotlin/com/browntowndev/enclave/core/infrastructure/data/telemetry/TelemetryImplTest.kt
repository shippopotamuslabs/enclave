package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import com.browntowndev.enclave.application.telemetry.markActiveTraceFailure
import com.browntowndev.enclave.core.infrastructure.data.FakeTelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.TelemetryDecodeResult
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.decode
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
import com.browntowndev.enclave.core.testing.FakeTelemetryUploadSchedulerPort
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.OutcomeFailureReason
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.SpanAttribute
import com.browntowndev.enclave.domain.model.telemetry.SpanKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryAppVersion
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryInstallIdHash
import com.browntowndev.enclave.domain.model.telemetry.TelemetryMetricName
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderName
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySessionId
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.TelemetryToolName
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.math.BigDecimal

class TelemetryImplTest {
    private val correlation =
        TelemetryCorrelationContext(
            sessionId = "session-123",
            installIdHash = "install-hash-abc",
            appVersion = "2.3.4",
        )

    private fun telemetry(
        dao: FakeTelemetryEventDao = FakeTelemetryEventDao(),
        errorTrackingEnabled: Boolean = true,
        correlationProvider: TelemetryCorrelationProviderPort = FakeTelemetryCorrelationProvider(correlation),
        scheduler: TelemetryUploadSchedulerPort? = null,
        spanRecorder: TelemetrySpanRecorder = RecordingTelemetrySpanRecorder(),
    ): TelemetryImpl =
        TelemetryImpl(
            dao = dao,
            errorTrackingGate = FakeAutomaticErrorTrackingGate(enabled = errorTrackingEnabled),
            correlationProvider = correlationProvider,
            telemetryUploadScheduler = scheduler,
            spanRecorder = spanRecorder,
        )

    private fun sampleInferenceOutcome() =
        InferenceOutcome(
            eventId = TelemetryEventId("evt-inf"),
            timestampMs = 1_717_000_000_000L,
            provider = TelemetryProviderName("OpenAI"),
            modelId = TelemetryModelId("gpt-4.1"),
            latencyMs = 1500L,
            tokenCount = 500,
            costUsd = BigDecimal("0.0025"),
            success = true,
        )

    private fun sampleToolOutcome() =
        ToolOutcome(
            eventId = TelemetryEventId("evt-tool"),
            timestampMs = 1_717_000_000_100L,
            toolName = TelemetryToolName("search"),
            latencyMs = 3000L,
            success = true,
        )

    private fun sampleProviderMetric() =
        ProviderMetric(
            eventId = TelemetryEventId("evt-metric"),
            timestampMs = 1_717_000_000_200L,
            provider = TelemetryProviderName("OpenAI"),
            metricName = TelemetryMetricName("ttfb_ms"),
            metricValue = 250.0,
            severity = TelemetrySeverity.INFO,
        )

    private fun sampleOperationOutcome() =
        OperationOutcome(
            eventId = TelemetryEventId("evt-op"),
            timestampMs = 1_717_000_000_300L,
            operationName = OperationName("model.download"),
            outcome = OperationOutcomeKind.FAILURE,
            errorType = OperationErrorType.SHA256_MISMATCH,
            latencyMs = 900L,
            retryAttempt = 2,
            isTerminal = false,
            correlationId = CorrelationId("AB3D-EFGH"),
        )

    @Test
    fun `consent off drops every event type and triggers no upload`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val scheduler = FakeTelemetryUploadSchedulerPort()
            val subject = telemetry(dao = dao, errorTrackingEnabled = false, scheduler = scheduler)

            subject.emit(sampleInferenceOutcome())
            subject.emit(sampleToolOutcome())
            subject.emit(sampleProviderMetric())
            subject.emit(sampleOperationOutcome())

            assertTrue(dao.insertedEvents.isEmpty())
            assertEquals(0, scheduler.triggerImmediateUploadCallCount)
        }

    @Test
    fun `consent on persists non-operation events with identical wire JSON and triggers immediate upload`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val scheduler = FakeTelemetryUploadSchedulerPort()
            val subject = telemetry(dao = dao, scheduler = scheduler)
            val inference = sampleInferenceOutcome()
            val tool = sampleToolOutcome()
            val metric = sampleProviderMetric()

            subject.emit(inference)
            subject.emit(tool)
            subject.emit(metric)

            assertEquals(
                listOf(inference.toEntity(), tool.toEntity(), metric.toEntity()).map { it.copy(createdAt = 0L) },
                dao.insertedEvents.map { it.copy(createdAt = 0L) },
            )
            assertEquals(3, scheduler.triggerImmediateUploadCallCount)
        }

    @Test
    fun `consent on persists cleanly when upload scheduler is null`() =
        runTest {
            withRecordingDebugLog { logging ->
                val dao = FakeTelemetryEventDao()
                val subject = telemetry(dao = dao, scheduler = null)
                val inference = sampleInferenceOutcome()

                subject.emit(inference)

                assertEquals(listOf(inference.toEntity().copy(createdAt = 0L)), dao.insertedEvents.map { it.copy(createdAt = 0L) })
                assertTrue(logging.warningCalls.isEmpty())
            }
        }

    @Test
    fun `consent on stamps OperationOutcome with correlation context`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val subject = telemetry(dao = dao)
            val outcome = sampleOperationOutcome()

            subject.emit(outcome)

            val expected =
                outcome.copy(
                    sessionId = TelemetrySessionId(correlation.sessionId),
                    installIdHash = TelemetryInstallIdHash(correlation.installIdHash),
                    appVersion = TelemetryAppVersion(correlation.appVersion),
                )
            val entity = dao.insertedEvents.single()
            assertEquals(expected.toEntity().copy(createdAt = 0L), entity.copy(createdAt = 0L))
            assertEquals(expected, (entity.decode() as TelemetryDecodeResult.Decoded).event)
        }

    @Test
    fun `emit redacts secrets in operationName before storage`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val subject = telemetry(dao = dao)
            val outcome =
                sampleOperationOutcome().copy(
                    operationName = OperationName("token=glc_eyJvIjoiMTIzNDU2In0= user@example.com"),
                )

            subject.emit(outcome)

            val persisted = dao.insertedEvents.single()
            assertFalse(persisted.payloadJson.contains("glc_eyJvIjoiMTIzNDU2In0="))
            assertFalse(persisted.payloadJson.contains("user@example.com"))
        }

    @Test
    fun `correlation failure still persists unstamped OperationOutcome`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val throwingProvider =
                object : TelemetryCorrelationProviderPort {
                    override fun correlationContext(): TelemetryCorrelationContext = throw IllegalStateException("unavailable")
                }
            val subject = telemetry(dao = dao, correlationProvider = throwingProvider)
            val outcome = sampleOperationOutcome()

            subject.emit(outcome)

            val entity = dao.insertedEvents.single()
            assertEquals(outcome.toEntity().copy(createdAt = 0L), entity.copy(createdAt = 0L))
            assertEquals(outcome, (entity.decode() as TelemetryDecodeResult.Decoded).event)
        }

    @Test
    fun `does not evict when row count equals MAX_ROWS`() =
        runTest {
            val dao = FakeTelemetryEventDao().apply { countResult = TelemetryImpl.MAX_ROWS }
            val scheduler = FakeTelemetryUploadSchedulerPort()
            val subject = telemetry(dao = dao, scheduler = scheduler)

            subject.emit(sampleInferenceOutcome())

            assertTrue(dao.evictOldestCalls.isEmpty())
            assertEquals(1, scheduler.triggerImmediateUploadCallCount)
        }

    @Test
    fun `evicts oldest batch when row count exceeds MAX_ROWS`() =
        runTest {
            val dao = FakeTelemetryEventDao().apply { countResult = TelemetryImpl.MAX_ROWS + 1 }
            val scheduler = FakeTelemetryUploadSchedulerPort()
            val subject = telemetry(dao = dao, scheduler = scheduler)

            subject.emit(sampleInferenceOutcome())

            assertEquals(listOf(TelemetryImpl.EVICTION_BATCH), dao.evictOldestCalls)
            assertEquals(1, scheduler.triggerImmediateUploadCallCount)
        }

    @Test
    fun `insert failure logs scrubbed warning and never throws`() =
        runTest {
            withRecordingDebugLog { logging ->
                val dao = FakeTelemetryEventDao().apply { insertFailure = RuntimeException("Disk full for user@example.com") }
                val scheduler = FakeTelemetryUploadSchedulerPort()
                val subject = telemetry(dao = dao, scheduler = scheduler)

                subject.emit(sampleInferenceOutcome())

                assertEquals(0, scheduler.triggerImmediateUploadCallCount)
                val warning = logging.warningCalls.single()
                assertEquals("TelemetryImpl", warning.first)
                assertTrue(warning.second.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
                assertFalse(warning.second.contains("user@example.com"))
            }
        }

    @Test
    fun `trace executes block and returns value`() =
        runTest {
            val subject = telemetry()
            val span =
                TraceSpan(
                    kind = SpanKind.OUTBOX_FLUSH,
                    attributes = listOf(SpanAttribute.Operation(OperationName("telemetry.flush"))),
                )

            val result = subject.trace(span) { 42 }

            assertEquals(42, result)
        }

    @Test
    fun `trace propagates block exceptions unchanged`() {
        val subject = telemetry()
        val boom = IllegalStateException("span failed")

        val thrown =
            assertThrows(IllegalStateException::class.java) {
                // runBlocking (not runTest): no stacktrace-recovery copy
                // across the withContext boundary, so identity must hold.
                kotlinx.coroutines.runBlocking {
                    subject.trace(TraceSpan(SpanKind.PROXY_REQUEST)) { throw boom }
                }
            }
        // Coroutines stacktrace recovery may copy across the withContext
        // boundary in debug builds; the original must survive as cause.
        assertTrue(thrown === boom || thrown.cause === boom, "expected boom or its recovery copy, got $thrown")
        assertEquals(boom.javaClass, thrown.javaClass)
    }

    @Test
    fun `trace stamps trace and span ids on events emitted inside the block only`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val recorder = RecordingTelemetrySpanRecorder()
            val subject = telemetry(dao = dao, spanRecorder = recorder)

            subject.emit(sampleOperationOutcome().copy(eventId = TelemetryEventId("evt-outside")))
            subject.trace(TraceSpan(SpanKind.AGENT_TURN)) {
                subject.emit(sampleOperationOutcome().copy(eventId = TelemetryEventId("evt-inside")))
            }

            assertEquals(2, dao.insertedEvents.size)
            val outside = dao.insertedEvents.first { it.id == "evt-outside" }
            val inside = dao.insertedEvents.first { it.id == "evt-inside" }
            assertFalse(outside.payloadJson.contains("traceId"))
            val started = recorder.startedSpans.single()
            assertTrue(inside.payloadJson.contains("\"traceId\":\"${started.traceId}\""))
            assertTrue(inside.payloadJson.contains("\"spanId\":\"${started.spanId}\""))
            assertEquals(1, started.endCount)
            assertNull(started.markedFailure)
        }

    @Test
    fun `trace with consent off runs block untraced and persists nothing`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val recorder = RecordingTelemetrySpanRecorder()
            val subject = telemetry(dao = dao, errorTrackingEnabled = false, spanRecorder = recorder)

            val result =
                subject.trace(TraceSpan(SpanKind.OUTBOX_FLUSH)) {
                    subject.emit(sampleOperationOutcome())
                    7
                }

            assertEquals(7, result)
            assertTrue(recorder.startedSpans.isEmpty())
            assertTrue(dao.insertedEvents.isEmpty())
        }

    @Test
    fun `trace marks thrown failures with bounded reason, ends span, and rethrows unchanged`() {
        val recorder = RecordingTelemetrySpanRecorder()
        val subject = telemetry(spanRecorder = recorder)
        val boom = IOException("No space left on device")

        val thrown =
            assertThrows(IOException::class.java) {
                kotlinx.coroutines.runBlocking {
                    subject.trace(TraceSpan(SpanKind.PROXY_REQUEST)) { throw boom }
                }
            }

        assertTrue(thrown === boom || thrown.cause === boom, "expected boom or its recovery copy, got $thrown")
        val started = recorder.startedSpans.single()
        assertEquals(OutcomeFailureReason(OperationErrorType.INSUFFICIENT_STORAGE), started.markedFailure)
        assertEquals(1, started.endCount)
    }

    @Test
    fun `trace records expected-failure marker from inside the block`() =
        runTest {
            val recorder = RecordingTelemetrySpanRecorder()
            val subject = telemetry(spanRecorder = recorder)

            val result =
                subject.trace(TraceSpan(SpanKind.OUTBOX_FLUSH)) {
                    markActiveTraceFailure(OutcomeFailureReason(OperationErrorType.RATE_LIMITED))
                    "ok"
                }

            assertEquals("ok", result)
            val started = recorder.startedSpans.single()
            assertEquals(OutcomeFailureReason(OperationErrorType.RATE_LIMITED), started.markedFailure)
            assertEquals(1, started.endCount)
        }

    @Test
    fun `trace ends cancelled spans without success or failure outcome`() {
        val recorder = RecordingTelemetrySpanRecorder()
        val subject = telemetry(spanRecorder = recorder)
        val boom = kotlinx.coroutines.CancellationException("cancelled")

        val thrown =
            assertThrows(kotlinx.coroutines.CancellationException::class.java) {
                kotlinx.coroutines.runBlocking {
                    subject.trace(TraceSpan(SpanKind.AGENT_TURN)) { throw boom }
                }
            }

        assertTrue(thrown === boom || thrown.cause === boom, "expected boom or its recovery copy, got $thrown")
        val started = recorder.startedSpans.single()
        assertEquals(1, started.cancelledEndCount)
        assertEquals(0, started.endCount)
        assertNull(started.markedFailure)
    }

    @Test
    fun `nested trace blocks parent child spans on the same trace`() =
        runTest {
            val recorder = RecordingTelemetrySpanRecorder()
            val subject = telemetry(spanRecorder = recorder)

            subject.trace(TraceSpan(SpanKind.AGENT_TURN)) {
                subject.trace(TraceSpan(SpanKind.PROXY_REQUEST)) { Unit }
            }

            assertEquals(2, recorder.startedSpans.size)
            val (parent, child) = recorder.startedSpans
            assertEquals(TelemetryTraceParent(traceId = parent.traceId, spanId = parent.spanId), child.parent)
            assertEquals(parent.traceId, child.traceId)
            assertEquals(1, parent.endCount)
            assertEquals(1, child.endCount)
        }
}
