package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.core.infrastructure.data.FakeTelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.TelemetryDecodeResult
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.decode
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
import com.browntowndev.enclave.core.testing.FakeTelemetryUploadSchedulerPort
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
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
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class TelemetryImplTest {
    private val correlation =
        TelemetryCorrelationContext(
            sessionId = "session-123",
            installIdHash = "install-hash-abc",
            appVersion = "2.3.4",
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
            val telemetry =
                TelemetryImpl(
                    dao = dao,
                    loggingPort = FakeLoggingPort(),
                    errorTrackingGate = FakeAutomaticErrorTrackingGate(enabled = false),
                    correlationProvider = FakeTelemetryCorrelationProvider(correlation),
                    telemetryUploadScheduler = scheduler,
                )

            telemetry.emit(sampleInferenceOutcome())
            telemetry.emit(sampleToolOutcome())
            telemetry.emit(sampleProviderMetric())
            telemetry.emit(sampleOperationOutcome())

            assertTrue(dao.insertedEvents.isEmpty())
            assertEquals(0, scheduler.triggerImmediateUploadCallCount)
        }

    @Test
    fun `consent on persists non-operation events with identical wire JSON and triggers immediate upload`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val scheduler = FakeTelemetryUploadSchedulerPort()
            val telemetry =
                TelemetryImpl(
                    dao = dao,
                    loggingPort = FakeLoggingPort(),
                    errorTrackingGate = FakeAutomaticErrorTrackingGate(enabled = true),
                    correlationProvider = FakeTelemetryCorrelationProvider(correlation),
                    telemetryUploadScheduler = scheduler,
                )
            val inference = sampleInferenceOutcome()
            val tool = sampleToolOutcome()
            val metric = sampleProviderMetric()

            telemetry.emit(inference)
            telemetry.emit(tool)
            telemetry.emit(metric)

            assertEquals(
                listOf(inference.toEntity(), tool.toEntity(), metric.toEntity()),
                dao.insertedEvents,
            )
            assertEquals(3, scheduler.triggerImmediateUploadCallCount)
        }

    @Test
    fun `consent on stamps OperationOutcome with correlation context`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val telemetry =
                TelemetryImpl(
                    dao = dao,
                    loggingPort = FakeLoggingPort(),
                    errorTrackingGate = FakeAutomaticErrorTrackingGate(enabled = true),
                    correlationProvider = FakeTelemetryCorrelationProvider(correlation),
                )
            val outcome = sampleOperationOutcome()

            telemetry.emit(outcome)

            val expected =
                outcome.copy(
                    sessionId = TelemetrySessionId(correlation.sessionId),
                    installIdHash = TelemetryInstallIdHash(correlation.installIdHash),
                    appVersion = TelemetryAppVersion(correlation.appVersion),
                )
            val entity = dao.insertedEvents.single()
            assertEquals(expected.toEntity(), entity)
            assertEquals(expected, (entity.decode() as TelemetryDecodeResult.Decoded).event)
        }

    @Test
    fun `correlation failure still persists unstamped OperationOutcome`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val throwingProvider =
                object : TelemetryCorrelationProviderPort {
                    override fun correlationContext(): TelemetryCorrelationContext = throw IllegalStateException("unavailable")
                }
            val telemetry =
                TelemetryImpl(
                    dao = dao,
                    loggingPort = FakeLoggingPort(),
                    errorTrackingGate = FakeAutomaticErrorTrackingGate(enabled = true),
                    correlationProvider = throwingProvider,
                )
            val outcome = sampleOperationOutcome()

            telemetry.emit(outcome)

            val entity = dao.insertedEvents.single()
            assertEquals(outcome.toEntity(), entity)
            assertEquals(outcome, (entity.decode() as TelemetryDecodeResult.Decoded).event)
        }

    @Test
    fun `evicts oldest batch when row count exceeds MAX_ROWS`() =
        runTest {
            val dao = FakeTelemetryEventDao().apply { countResult = TelemetryImpl.MAX_ROWS + 1 }
            val scheduler = FakeTelemetryUploadSchedulerPort()
            val telemetry =
                TelemetryImpl(
                    dao = dao,
                    loggingPort = FakeLoggingPort(),
                    errorTrackingGate = FakeAutomaticErrorTrackingGate(enabled = true),
                    correlationProvider = FakeTelemetryCorrelationProvider(correlation),
                    telemetryUploadScheduler = scheduler,
                )

            telemetry.emit(sampleInferenceOutcome())

            assertEquals(listOf(TelemetryImpl.EVICTION_BATCH), dao.evictOldestCalls)
            assertEquals(1, scheduler.triggerImmediateUploadCallCount)
        }

    @Test
    fun `insert failure logs scrubbed warning and never throws`() =
        runTest {
            val dao = FakeTelemetryEventDao().apply { insertFailure = RuntimeException("Disk full for user@example.com") }
            val loggingPort = FakeLoggingPort()
            val scheduler = FakeTelemetryUploadSchedulerPort()
            val telemetry =
                TelemetryImpl(
                    dao = dao,
                    loggingPort = loggingPort,
                    errorTrackingGate = FakeAutomaticErrorTrackingGate(enabled = true),
                    correlationProvider = FakeTelemetryCorrelationProvider(correlation),
                    telemetryUploadScheduler = scheduler,
                )

            telemetry.emit(sampleInferenceOutcome())

            assertEquals(0, scheduler.triggerImmediateUploadCallCount)
            val warning = loggingPort.warningCalls.single()
            assertEquals("TelemetryImpl", warning.first)
            assertTrue(warning.second.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
            assertFalse(warning.second.contains("user@example.com"))
        }

    @Test
    fun `trace executes block and returns value`() =
        runTest {
            val telemetry =
                TelemetryImpl(
                    dao = FakeTelemetryEventDao(),
                    loggingPort = FakeLoggingPort(),
                    errorTrackingGate = FakeAutomaticErrorTrackingGate(enabled = true),
                    correlationProvider = FakeTelemetryCorrelationProvider(correlation),
                )
            val span =
                TraceSpan(
                    kind = SpanKind.OUTBOX_FLUSH,
                    attributes = listOf(SpanAttribute.Operation(OperationName("telemetry.flush"))),
                )

            val result = telemetry.trace(span) { 42 }

            assertEquals(42, result)
        }

    @Test
    fun `trace propagates block exceptions unchanged`() {
        val telemetry =
            TelemetryImpl(
                dao = FakeTelemetryEventDao(),
                loggingPort = FakeLoggingPort(),
                errorTrackingGate = FakeAutomaticErrorTrackingGate(enabled = true),
                correlationProvider = FakeTelemetryCorrelationProvider(correlation),
            )
        val boom = IllegalStateException("span failed")

        val thrown =
            assertThrows(IllegalStateException::class.java) {
                kotlinx.coroutines.test.runTest {
                    telemetry.trace(TraceSpan(SpanKind.PROXY_REQUEST)) { throw boom }
                }
            }
        assertEquals(boom, thrown)
    }
}
