package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.api.logs.LogRecordBuilder
import io.opentelemetry.api.logs.Logger
import io.opentelemetry.api.logs.Severity
import io.opentelemetry.api.metrics.DoubleHistogram
import io.opentelemetry.api.metrics.DoubleHistogramBuilder
import io.opentelemetry.api.metrics.LongCounter
import io.opentelemetry.api.metrics.LongCounterBuilder
import io.opentelemetry.api.metrics.Meter
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.math.BigDecimal
import java.time.Instant

class OtelTelemetryEmitterTest {
    private data class CapturedLog(
        val timestamp: Instant?,
        val severity: Severity?,
        val body: String?,
        val attributes: Attributes,
    )

    private data class CapturedMetric(
        val value: Double,
        val attributes: Attributes,
    )

    private data class CapturedCounter(
        val instrumentName: String,
        val value: Long,
        val attributes: Attributes,
    )

    private val capturedLogs = mutableListOf<CapturedLog>()
    private val capturedMetrics = mutableListOf<CapturedMetric>()
    private val capturedCounters = mutableListOf<CapturedCounter>()
    private val loggingPort = FakeLoggingPort()

    private val correlationProvider =
        FakeTelemetryCorrelationProvider(
            TelemetryCorrelationContext(
                sessionId = "session-test-1",
                installIdHash = "install-hash-test-1",
                appVersion = "1.2.3-test",
            ),
        )

    private fun defaultValue(returnType: Class<*>): Any? =
        when (returnType) {
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Double.TYPE -> 0.0
            else -> null
        }

    private fun <T> proxy(
        iface: Class<T>,
        handler: (method: Method, args: Array<out Any?>?) -> Any?,
    ): T {
        val invocationHandler =
            InvocationHandler { _, method, args ->
                when (method.name) {
                    "toString" -> "fake-${iface.simpleName}"
                    "hashCode" -> System.identityHashCode(iface)
                    "equals" -> false
                    else -> handler(method, args) ?: defaultValue(method.returnType)
                }
            }
        @Suppress("UNCHECKED_CAST")
        return Proxy.newProxyInstance(iface.classLoader, arrayOf(iface), invocationHandler) as T
    }

    private fun fakeLogger(): Logger {
        var timestamp: Instant? = null
        var severity: Severity? = null
        var body: String? = null
        var attributes: Attributes = Attributes.empty()
        lateinit var builder: LogRecordBuilder
        builder =
            proxy(LogRecordBuilder::class.java) { method, args ->
                when (method.name) {
                    "setTimestamp" -> timestamp = args?.get(0) as? Instant
                    "setSeverity" -> severity = args?.get(0) as? Severity
                    "setBody" -> body = args?.get(0) as? String
                    "setAllAttributes" -> attributes = args?.get(0) as Attributes
                    "emit" -> {
                        capturedLogs.add(CapturedLog(timestamp, severity, body, attributes))
                        timestamp = null
                        severity = null
                        body = null
                        attributes = Attributes.empty()
                    }
                }
                builder
            }
        return proxy(Logger::class.java) { method, _ ->
            when (method.name) {
                "logRecordBuilder" -> builder
                else -> null
            }
        }
    }

    private fun fakeMeter(): Meter {
        val histogram =
            proxy(DoubleHistogram::class.java) { method, args ->
                if (method.name == "record") {
                    capturedMetrics.add(
                        CapturedMetric(
                            value = args?.get(0) as Double,
                            attributes = args.getOrNull(1) as? Attributes ?: Attributes.empty(),
                        ),
                    )
                }
                null
            }
        lateinit var builder: DoubleHistogramBuilder
        builder =
            proxy(DoubleHistogramBuilder::class.java) { method, _ ->
                when (method.name) {
                    "build" -> histogram
                    else -> builder
                }
            }
        val counterBuilders = mutableMapOf<String, LongCounterBuilder>()
        return proxy(Meter::class.java) { method, args ->
            when (method.name) {
                "histogramBuilder" -> builder
                "counterBuilder" -> {
                    val name = args?.get(0) as? String ?: ""
                    counterBuilders.getOrPut(name) {
                        val namedCounter =
                            proxy(LongCounter::class.java) { cMethod, cArgs ->
                                if (cMethod.name == "add") {
                                    capturedCounters.add(
                                        CapturedCounter(
                                            instrumentName = name,
                                            value = cArgs?.get(0) as Long,
                                            attributes = cArgs.getOrNull(1) as? Attributes ?: Attributes.empty(),
                                        ),
                                    )
                                }
                                null
                            }
                        lateinit var namedBuilder: LongCounterBuilder
                        namedBuilder =
                            proxy(LongCounterBuilder::class.java) { bMethod, _ ->
                                when (bMethod.name) {
                                    "build" -> namedCounter
                                    else -> namedBuilder
                                }
                            }
                        namedBuilder
                    }
                }
                else -> null
            }
        }
    }

    private fun emitter(token: String? = "cached-token"): OtelTelemetryEmitter {
        val tokenCache =
            FirebaseIdTokenCache(
                FirebaseIdTokenProvider { token },
                FakeLoggingPort(),
            )
        return OtelTelemetryEmitter(
            tokenCache = tokenCache,
            loggingPort = loggingPort,
            correlationProvider = correlationProvider,
            loggerProvider = { fakeLogger() },
            meterProvider = { fakeMeter() },
        )
    }

    private fun stringAttr(
        attributes: Attributes,
        key: String,
    ): Any? = attributes.asMap()[AttributeKey.stringKey(key)]

    private fun attributeKeys(attributes: Attributes): Set<String> =
        attributes
            .asMap()
            .keys
            .map { it.key }
            .toSet()

    @Test
    fun `inference outcome becomes structured log record at its own severity`() =
        runTest {
            val outcome =
                InferenceOutcome(
                    eventId = "evt-inf-1",
                    timestampMs = 1_716_854_400_000L,
                    provider = "OpenAI",
                    modelId = "gpt-test",
                    latencyMs = 120L,
                    tokenCount = 42,
                    costUsd = BigDecimal("0.01"),
                    success = false,
                    errorMessage = "rate limited",
                    severity = TelemetrySeverity.WARNING,
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            assertEquals(1, capturedLogs.size)
            val log = capturedLogs.single()
            assertEquals(Instant.ofEpochMilli(1_716_854_400_000L), log.timestamp)
            // Expected failures keep their outcome severity; not escalated to ERROR.
            assertEquals(Severity.WARN, log.severity)
            assertEquals("INFERENCE_OUTCOME", log.body)
            assertEquals("evt-inf-1", stringAttr(log.attributes, "enclave.event.id"))
            assertEquals("OpenAI", stringAttr(log.attributes, "provider"))
            assertEquals("gpt-test", stringAttr(log.attributes, "model.id"))
            assertEquals(
                120L,
                log.attributes.asMap()[AttributeKey.longKey("latency.ms")],
            )
            assertEquals(
                42L,
                log.attributes.asMap()[AttributeKey.longKey("token.count")],
            )
            assertEquals(
                false,
                log.attributes.asMap()[AttributeKey.booleanKey("success")],
            )
            assertEquals("rate limited", stringAttr(log.attributes, "error.message"))
            assertTrue(capturedMetrics.isEmpty())
        }

    @Test
    fun `tool outcome becomes a structured log record`() =
        runTest {
            val tool =
                ToolOutcome(
                    eventId = "evt-tool-1",
                    timestampMs = 10L,
                    toolName = "web_search",
                    latencyMs = 55L,
                    success = true,
                    errorMessage = null,
                    severity = TelemetrySeverity.INFO,
                    provider = "Tavily",
                    modelId = null,
                )

            val result = emitter().emitBatch(listOf(tool.toEntity()))

            assertTrue(result.isSuccess)
            assertEquals(1, capturedLogs.size)
            val toolLog = capturedLogs[0]
            assertEquals(Severity.INFO, toolLog.severity)
            assertEquals("web_search", stringAttr(toolLog.attributes, "tool.name"))
            assertEquals("Tavily", stringAttr(toolLog.attributes, "provider"))
            assertEquals(
                true,
                toolLog.attributes.asMap()[AttributeKey.booleanKey("success")],
            )
        }

    // ENC-281: rows persisted under the legacy kind before the OTLP
    // exception path was deleted are consumed and dropped — the batch
    // still succeeds (so the upload adapter deletes them) and sibling
    // events are still emitted.
    @Test
    fun `legacy exception-record row is skipped and the batch still succeeds`() =
        runTest {
            val legacy =
                TelemetryEventEntity(
                    id = "evt-exc-legacy",
                    eventType = "EXCEPTION_RECORD",
                    timestampMs = 20L,
                    severity = "ERROR",
                    payloadJson =
                        """{"eventId":"evt-exc-legacy","timestampMs":20,"tag":"ToolExecutor","message":"boom","throwableType":"IllegalStateException","stackTrace":"at com.example.Tool.run","severity":"ERROR","classification":"EXCEPTIONAL"}""",
                )
            val tool =
                ToolOutcome(
                    eventId = "evt-tool-2",
                    timestampMs = 30L,
                    toolName = "web_search",
                    latencyMs = 55L,
                    success = true,
                    errorMessage = null,
                    severity = TelemetrySeverity.INFO,
                    provider = "Tavily",
                    modelId = null,
                )

            val result = emitter().emitBatch(listOf(legacy, tool.toEntity()))

            assertTrue(result.isSuccess)
            assertEquals(1, capturedLogs.size)
            assertEquals("TOOL_OUTCOME", capturedLogs.single().body)
            assertEquals(
                listOf("OtelTelemetryEmitter" to "Dropping legacy telemetry event EXCEPTION_RECORD"),
                loggingPort.warningCalls,
            )
        }

    @Test
    fun `provider metric becomes a real metric observation, not a log`() =
        runTest {
            val metric =
                ProviderMetric(
                    eventId = "evt-metric-1",
                    timestampMs = 30L,
                    provider = "Anthropic",
                    metricName = "cache_read_ratio",
                    metricValue = 0.75,
                    severity = TelemetrySeverity.INFO,
                    baseUrl = "https://api.anthropic.com",
                )

            val result = emitter().emitBatch(listOf(metric.toEntity()))

            assertTrue(result.isSuccess)
            assertTrue(capturedLogs.isEmpty())
            assertEquals(1, capturedMetrics.size)
            val recorded = capturedMetrics.single()
            assertEquals(0.75, recorded.value, 1e-9)
            assertEquals("Anthropic", stringAttr(recorded.attributes, "provider"))
            assertEquals("cache_read_ratio", stringAttr(recorded.attributes, "metric.name"))
        }

    @Test
    fun `secrets in payload fields are scrubbed on the emit path`() =
        runTest {
            // Bypass the mapper-level redactor: a raw entity whose payloadJson
            // still contains a token and an email must not leak either.
            val entity =
                TelemetryEventEntity(
                    id = "evt-secret-1",
                    eventType = "INFERENCE_OUTCOME",
                    timestampMs = 40L,
                    severity = "ERROR",
                    payloadJson =
                        """{"eventId":"evt-secret-1","timestampMs":40,"provider":"OpenAI","modelId":"m","latencyMs":1,"success":false,"errorMessage":"token=glc_eyJvIjoiMTIzNDU2In0= user@example.com","severity":"ERROR"}""",
                )

            val result = emitter().emitBatch(listOf(entity))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            val allValues =
                log.attributes
                    .asMap()
                    .values
                    .joinToString(" ")
            assertFalse(allValues.contains("glc_eyJvIjoiMTIzNDU2In0="))
            assertFalse(allValues.contains("user@example.com"))
        }

    @Test
    fun `undecodable entity falls back to a scrubbed generic record`() =
        runTest {
            val entity =
                TelemetryEventEntity(
                    id = "evt-unknown-1",
                    eventType = "SOMETHING_ELSE",
                    timestampMs = 50L,
                    severity = "INFO",
                    payloadJson = "{}",
                )

            val result = emitter().emitBatch(listOf(entity))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals("SOMETHING_ELSE", log.body)
            // Fallback preserves the entity's recorded severity.
            assertEquals(Severity.INFO, log.severity)
            assertEquals("evt-unknown-1", stringAttr(log.attributes, "enclave.event.id"))
            assertTrue(stringAttr(log.attributes, "enclave.emit.error") != null)
        }

    @Test
    fun `emit refreshes the cached id token before emitting`() =
        runTest {
            val tokenCache =
                FirebaseIdTokenCache(
                    FirebaseIdTokenProvider { "fresh-token" },
                    FakeLoggingPort(),
                )
            val otelEmitter =
                OtelTelemetryEmitter(
                    tokenCache = tokenCache,
                    loggingPort = FakeLoggingPort(),
                    correlationProvider = correlationProvider,
                    loggerProvider = { fakeLogger() },
                    meterProvider = { fakeMeter() },
                )
            val outcome =
                InferenceOutcome(
                    eventId = "evt-token-1",
                    timestampMs = 60L,
                    provider = "OpenAI",
                    modelId = "gpt-test",
                    latencyMs = 1L,
                    tokenCount = null,
                    costUsd = null,
                    success = true,
                    errorMessage = null,
                    severity = TelemetrySeverity.INFO,
                )

            val result = otelEmitter.emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            assertEquals("fresh-token", tokenCache.cachedToken())
            assertEquals("Bearer fresh-token", tokenCache.authorizationHeader())
        }

    @Test
    fun `operation success emits INFO log and low-cardinality counter without failure keys`() =
        runTest {
            val outcome =
                OperationOutcome(
                    eventId = "evt-op-success",
                    timestampMs = 70L,
                    operationName = "model.download",
                    outcome = OperationOutcomeKind.SUCCESS,
                    latencyMs = 250L,
                    correlationId = "AB3D-EFGH",
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals(Severity.INFO, log.severity)
            assertEquals("OPERATION_OUTCOME", log.body)
            assertEquals("OPERATION_OUTCOME", stringAttr(log.attributes, "enclave.event.type"))
            assertEquals("model.download", stringAttr(log.attributes, "operation.name"))
            assertEquals("success", stringAttr(log.attributes, "operation.outcome"))
            assertEquals(250L, log.attributes.asMap()[AttributeKey.longKey("latency.ms")])
            assertEquals("session-test-1", stringAttr(log.attributes, "session.id"))
            assertEquals(
                "install-hash-test-1",
                stringAttr(log.attributes, "enclave.install.id_hash"),
            )
            assertEquals("1.2.3-test", stringAttr(log.attributes, "app.version"))
            assertEquals("AB3D-EFGH", stringAttr(log.attributes, "correlation.id"))
            val logKeys = attributeKeys(log.attributes)
            assertFalse(logKeys.contains("enclave.failure.class"))
            assertFalse(logKeys.contains("error.type"))
            assertFalse(logKeys.contains("error.message"))

            val counter = capturedCounters.single()
            assertEquals(1L, counter.value)
            assertEquals(
                setOf("operation.name", "operation.outcome"),
                attributeKeys(counter.attributes),
            )
            assertEquals("model.download", stringAttr(counter.attributes, "operation.name"))
            assertEquals("success", stringAttr(counter.attributes, "operation.outcome"))
            val counterValues =
                counter.attributes
                    .asMap()
                    .values
                    .joinToString(" ")
            assertFalse(counterValues.contains("session-test-1"))
            assertFalse(counterValues.contains("install-hash-test-1"))
            assertFalse(counterValues.contains("AB3D-EFGH"))
        }

    @Test
    fun `operation success with detail emits error message on the log but not the counter`() =
        runTest {
            val outcome =
                OperationOutcome(
                    eventId = "evt-op-success-detail",
                    timestampMs = 75L,
                    operationName = "settings.provider.vault_save",
                    outcome = OperationOutcomeKind.SUCCESS,
                    errorMessage = "migration=legacy_device_credential",
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals(Severity.INFO, log.severity)
            assertEquals(
                "migration=legacy_device_credential",
                stringAttr(log.attributes, "error.message"),
            )
            assertFalse(attributeKeys(log.attributes).contains("enclave.failure.class"))
            assertFalse(attributeKeys(log.attributes).contains("error.type"))

            val counter = capturedCounters.single()
            assertEquals(
                setOf("operation.name", "operation.outcome"),
                attributeKeys(counter.attributes),
            )
            assertFalse(attributeKeys(counter.attributes).contains("error.message"))
        }

    @Test
    fun `expected operation failure emits WARN log and counter with exactly the allowed keys`() =
        runTest {
            val outcome =
                OperationOutcome(
                    eventId = "evt-op-expected",
                    timestampMs = 80L,
                    operationName = "model.download",
                    outcome = OperationOutcomeKind.FAILURE,
                    failureClass = FailureClassification.EXPECTED,
                    errorType = OperationErrorType.NETWORK_TIMEOUT,
                    errorMessage = "timed out after 30s",
                    latencyMs = 900L,
                    retryAttempt = 2,
                    isTerminal = false,
                    correlationId = "AB3D-EFGH",
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals(Severity.WARN, log.severity)
            assertEquals("failure", stringAttr(log.attributes, "operation.outcome"))
            assertEquals("expected", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("network_timeout", stringAttr(log.attributes, "error.type"))
            assertEquals("timed out after 30s", stringAttr(log.attributes, "error.message"))
            assertEquals(900L, log.attributes.asMap()[AttributeKey.longKey("latency.ms")])
            assertEquals(2L, log.attributes.asMap()[AttributeKey.longKey("retry.attempt")])
            assertEquals(
                false,
                log.attributes.asMap()[AttributeKey.booleanKey("is.terminal")],
            )
            assertEquals("AB3D-EFGH", stringAttr(log.attributes, "correlation.id"))

            val counter = capturedCounters.single()
            assertEquals(1L, counter.value)
            assertEquals(
                setOf(
                    "operation.name",
                    "operation.outcome",
                    "enclave.failure.class",
                    "error.type",
                ),
                attributeKeys(counter.attributes),
            )
            assertEquals("expected", stringAttr(counter.attributes, "enclave.failure.class"))
            assertEquals("network_timeout", stringAttr(counter.attributes, "error.type"))
            val counterValues =
                counter.attributes
                    .asMap()
                    .values
                    .joinToString(" ")
            assertFalse(counterValues.contains("timed out after 30s"))
            assertFalse(counterValues.contains("session-test-1"))
            assertFalse(counterValues.contains("install-hash-test-1"))
            assertFalse(counterValues.contains("AB3D-EFGH"))
        }

    @Test
    fun `exceptional operation failure emits ERROR log and exceptional counter`() =
        runTest {
            val outcome =
                OperationOutcome(
                    eventId = "evt-op-exceptional",
                    timestampMs = 90L,
                    operationName = "cloud.sync",
                    outcome = OperationOutcomeKind.FAILURE,
                    failureClass = FailureClassification.EXCEPTIONAL,
                    errorType = OperationErrorType.SHA256_MISMATCH,
                    errorMessage = "store corrupt",
                    isTerminal = true,
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals(Severity.ERROR, log.severity)
            assertEquals("exceptional", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("sha256_mismatch", stringAttr(log.attributes, "error.type"))
            assertEquals(true, log.attributes.asMap()[AttributeKey.booleanKey("is.terminal")])
            assertFalse(attributeKeys(log.attributes).contains("correlation.id"))

            val counter = capturedCounters.single()
            assertEquals("exceptional", stringAttr(counter.attributes, "enclave.failure.class"))
            assertEquals(
                setOf(
                    "operation.name",
                    "operation.outcome",
                    "enclave.failure.class",
                    "error.type",
                ),
                attributeKeys(counter.attributes),
            )
        }

    @Test
    fun `operation error message is scrubbed on the emit path`() =
        runTest {
            // Bypass the mapper-level redactor: raw payload still containing
            // a token and an email must not leak on either signal.
            val entity =
                TelemetryEventEntity(
                    id = "evt-op-secret-1",
                    eventType = "OPERATION_OUTCOME",
                    timestampMs = 100L,
                    severity = "WARNING",
                    payloadJson =
                        """{"eventId":"evt-op-secret-1","timestampMs":100,"operationName":"model.download","outcome":"failure","failureClass":"EXPECTED","errorType":"network_timeout","errorMessage":"token=glc_eyJvIjoiMTIzNDU2In0= user@example.com","correlationId":"AB3D-EFGH"}""",
                )

            val result = emitter().emitBatch(listOf(entity))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            val logValues =
                log.attributes
                    .asMap()
                    .values
                    .joinToString(" ")
            assertFalse(logValues.contains("glc_eyJvIjoiMTIzNDU2In0="))
            assertFalse(logValues.contains("user@example.com"))
            val counter = capturedCounters.single()
            val counterValues =
                counter.attributes
                    .asMap()
                    .values
                    .joinToString(" ")
            assertFalse(counterValues.contains("glc_eyJvIjoiMTIzNDU2In0="))
            assertFalse(counterValues.contains("user@example.com"))
            assertFalse(counterValues.contains("AB3D-EFGH"))
        }

    @Test
    fun `inference failure without failure fields stamps expected and unknown defaults`() =
        runTest {
            val outcome =
                InferenceOutcome(
                    eventId = "evt-inf-defaults",
                    timestampMs = 110L,
                    provider = "OpenAI",
                    modelId = "gpt-test",
                    latencyMs = 10L,
                    tokenCount = null,
                    costUsd = null,
                    success = false,
                    errorMessage = "boom",
                    severity = TelemetrySeverity.WARNING,
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals("expected", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("unknown", stringAttr(log.attributes, "error.type"))
            assertEquals("session-test-1", stringAttr(log.attributes, "session.id"))
            assertEquals(
                "install-hash-test-1",
                stringAttr(log.attributes, "enclave.install.id_hash"),
            )
            assertEquals("1.2.3-test", stringAttr(log.attributes, "app.version"))
            assertFalse(attributeKeys(log.attributes).contains("correlation.id"))
        }

    @Test
    fun `inference failure stamps its declared failure fields`() =
        runTest {
            val outcome =
                InferenceOutcome(
                    eventId = "evt-inf-fields",
                    timestampMs = 120L,
                    provider = "OpenAI",
                    modelId = "gpt-test",
                    latencyMs = 10L,
                    tokenCount = null,
                    costUsd = null,
                    success = false,
                    errorMessage = "boom",
                    severity = TelemetrySeverity.ERROR,
                    failureClass = FailureClassification.EXCEPTIONAL,
                    errorType = OperationErrorType.NETWORK_TIMEOUT,
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals("exceptional", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("network_timeout", stringAttr(log.attributes, "error.type"))
            assertEquals("session-test-1", stringAttr(log.attributes, "session.id"))
        }

    @Test
    fun `inference and tool successes omit failure attributes but carry correlation`() =
        runTest {
            val inference =
                InferenceOutcome(
                    eventId = "evt-inf-ok",
                    timestampMs = 130L,
                    provider = "OpenAI",
                    modelId = "gpt-test",
                    latencyMs = 10L,
                    tokenCount = 1,
                    costUsd = null,
                    success = true,
                    errorMessage = null,
                    severity = TelemetrySeverity.INFO,
                )
            val tool =
                ToolOutcome(
                    eventId = "evt-tool-ok",
                    timestampMs = 140L,
                    toolName = "web_search",
                    latencyMs = 5L,
                    success = true,
                    errorMessage = null,
                    severity = TelemetrySeverity.INFO,
                )

            val result = emitter().emitBatch(listOf(inference.toEntity(), tool.toEntity()))

            assertTrue(result.isSuccess)
            assertEquals(2, capturedLogs.size)
            capturedLogs.forEach { log ->
                val keys = attributeKeys(log.attributes)
                assertFalse(keys.contains("enclave.failure.class"))
                assertFalse(keys.contains("error.type"))
                assertEquals("session-test-1", stringAttr(log.attributes, "session.id"))
                assertEquals(
                    "install-hash-test-1",
                    stringAttr(log.attributes, "enclave.install.id_hash"),
                )
                assertEquals("1.2.3-test", stringAttr(log.attributes, "app.version"))
            }
        }

    @Test
    fun `tool failure stamps expected and unknown defaults with correlation`() =
        runTest {
            val tool =
                ToolOutcome(
                    eventId = "evt-tool-defaults",
                    timestampMs = 150L,
                    toolName = "web_search",
                    latencyMs = 5L,
                    success = false,
                    errorMessage = "down",
                    severity = TelemetrySeverity.WARNING,
                )

            val result = emitter().emitBatch(listOf(tool.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals("expected", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("unknown", stringAttr(log.attributes, "error.type"))
            assertEquals("session-test-1", stringAttr(log.attributes, "session.id"))
            assertEquals("1.2.3-test", stringAttr(log.attributes, "app.version"))
        }

    // ENC-942 dedupe characterization: the failure tail shared by the
    // inference and tool outcome emitters (failure class + error type,
    // present only on failure) must not drift between the two signals.
    @Test
    fun `inference failure carries failure class and error type like tool failures`() =
        runTest {
            val outcome =
                InferenceOutcome(
                    eventId = "evt-inf-failure-tail",
                    timestampMs = 160L,
                    provider = "OpenAI",
                    modelId = "gpt-test",
                    latencyMs = 90L,
                    tokenCount = null,
                    costUsd = null,
                    success = false,
                    errorMessage = "timed out",
                    severity = TelemetrySeverity.ERROR,
                    failureClass = FailureClassification.EXCEPTIONAL,
                    errorType = OperationErrorType.NETWORK_TIMEOUT,
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals(
                false,
                log.attributes.asMap()[AttributeKey.booleanKey("success")],
            )
            assertEquals("timed out", stringAttr(log.attributes, "error.message"))
            assertEquals("exceptional", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("network_timeout", stringAttr(log.attributes, "error.type"))
        }

    @Test
    fun `inference and tool successes carry no failure keys`() =
        runTest {
            val inference =
                InferenceOutcome(
                    eventId = "evt-inf-success-tail",
                    timestampMs = 170L,
                    provider = "OpenAI",
                    modelId = "gpt-test",
                    latencyMs = 10L,
                    tokenCount = 3,
                    costUsd = null,
                    success = true,
                    errorMessage = null,
                    severity = TelemetrySeverity.INFO,
                )
            val tool =
                ToolOutcome(
                    eventId = "evt-tool-success-tail",
                    timestampMs = 180L,
                    toolName = "web_search",
                    latencyMs = 5L,
                    success = true,
                    errorMessage = null,
                    severity = TelemetrySeverity.INFO,
                )

            val result = emitter().emitBatch(listOf(inference.toEntity(), tool.toEntity()))

            assertTrue(result.isSuccess)
            assertEquals(2, capturedLogs.size)
            capturedLogs.forEach { log ->
                val keys = attributeKeys(log.attributes)
                assertFalse(keys.contains("enclave.failure.class"))
                assertFalse(keys.contains("error.type"))
                assertFalse(keys.contains("error.message"))
            }
        }

    @Test
    fun `proxy base url derives from project id`() {
        assertEquals(
            "https://us-central1-enclave-497101.cloudfunctions.net/otelProxy",
            otlpProxyBaseUrl("enclave-497101"),
        )
    }

    @Test
    fun `recordOutboxDropped emits bounded-enum counter for stale horizon`() =
        runTest {
            val result =
                emitter().recordOutboxDropped(
                    count = 4,
                    reason = OutboxDropReason.STALE_PAST_LOKI_HORIZON,
                    refreshToken = true,
                )

            assertTrue(result.isSuccess)
            assertTrue(capturedLogs.isEmpty())
            val counter = capturedCounters.single()
            assertEquals(OtelTelemetryEmitter.OUTBOX_DROPPED_INSTRUMENT, counter.instrumentName)
            assertEquals("enclave.telemetry.outbox.dropped", counter.instrumentName)
            assertEquals(4L, counter.value)
            assertEquals(
                setOf("drop.reason", "drop.source"),
                attributeKeys(counter.attributes),
            )
            assertEquals("stale_past_loki_horizon", stringAttr(counter.attributes, "drop.reason"))
            assertEquals("client", stringAttr(counter.attributes, "drop.source"))
        }

    @Test
    fun `recordOutboxDropped skips token refresh when refreshToken is false and does not log failures`() =
        runTest {
            var refreshCalls = 0
            val tokenCache =
                FirebaseIdTokenCache(
                    FirebaseIdTokenProvider {
                        refreshCalls++
                        "token"
                    },
                    FakeLoggingPort(),
                )
            val failingEmitter =
                OtelTelemetryEmitter(
                    tokenCache = tokenCache,
                    loggingPort = loggingPort,
                    correlationProvider = correlationProvider,
                    loggerProvider = { fakeLogger() },
                    meterProvider = { throw IllegalStateException("meter boom") },
                )

            val result =
                failingEmitter.recordOutboxDropped(
                    count = 2,
                    reason = OutboxDropReason.STALE_PAST_LOKI_HORIZON,
                    refreshToken = false,
                )

            assertTrue(result.isFailure)
            assertEquals(0, refreshCalls)
            assertTrue(loggingPort.warningCalls.isEmpty())
        }

    @Test
    fun `recordOutboxDropped ignores non-positive counts`() =
        runTest {
            val result =
                emitter().recordOutboxDropped(
                    count = 0,
                    reason = OutboxDropReason.STALE_PAST_LOKI_HORIZON,
                    refreshToken = true,
                )

            assertTrue(result.isSuccess)
            assertTrue(capturedCounters.isEmpty())
        }
}
