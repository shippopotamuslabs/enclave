package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.TelemetryTraceStamp
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.withTraceStamp
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.DecisionConfigId
import com.browntowndev.enclave.domain.model.telemetry.DecisionFailureReason
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.EntitlementStateKind
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.StateTransitionCause
import com.browntowndev.enclave.domain.model.telemetry.TelemetryBaseUrl
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryExceptionClass
import com.browntowndev.enclave.domain.model.telemetry.TelemetryExceptionMessage
import com.browntowndev.enclave.domain.model.telemetry.TelemetryMetricName
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderName
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.TelemetryToolName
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

    private var capturedBucketBoundaries: List<Double>? = null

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
            proxy(DoubleHistogramBuilder::class.java) { method, args ->
                when (method.name) {
                    "setExplicitBucketBoundariesAdvice" -> {
                        @Suppress("UNCHECKED_CAST")
                        capturedBucketBoundaries = args?.firstOrNull() as? List<Double>
                        builder
                    }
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
            )
        return OtelTelemetryEmitter(
            tokenCache = tokenCache,
            correlationProvider = correlationProvider,
            loggerProvider = { fakeLogger() },
            meterProvider = { fakeMeter() },
            isSdkRegistered = { true },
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
    fun `inference outcome becomes structured log record without error message`() =
        runTest {
            val outcome =
                InferenceOutcome(
                    eventId = TelemetryEventId("evt-inf-1"),
                    timestampMs = 1_716_854_400_000L,
                    provider = TelemetryProviderName("OpenAI"),
                    modelId = TelemetryModelId("gpt-test"),
                    latencyMs = 120L,
                    tokenCount = 42,
                    costUsd = BigDecimal("0.01"),
                    success = false,
                    errorType = OperationErrorType.RATE_LIMITED,
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            assertEquals(1, capturedLogs.size)
            val log = capturedLogs.single()
            assertEquals(Instant.ofEpochMilli(1_716_854_400_000L), log.timestamp)
            assertEquals(Severity.WARN, log.severity)
            assertEquals("INFERENCE_OUTCOME", log.body)
            assertEquals("evt-inf-1", stringAttr(log.attributes, "enclave.event.id"))
            assertEquals("OpenAI", stringAttr(log.attributes, "provider"))
            assertEquals("gpt-test", stringAttr(log.attributes, "model.id"))
            assertEquals(120L, log.attributes.asMap()[AttributeKey.longKey("latency.ms")])
            assertEquals(42L, log.attributes.asMap()[AttributeKey.longKey("token.count")])
            assertEquals(false, log.attributes.asMap()[AttributeKey.booleanKey("success")])
            assertEquals("expected", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("rate_limited", stringAttr(log.attributes, "error.type"))
            assertFalse(attributeKeys(log.attributes).contains("error.message"))
            assertFalse(attributeKeys(log.attributes).contains("trace_id"))
            assertTrue(capturedMetrics.isEmpty())
        }

    @Test
    fun `trace-stamped row becomes log record with trace_id and span_id metadata`() =
        runTest {
            val outcome =
                OperationOutcome(
                    eventId = TelemetryEventId("evt-op-trace"),
                    timestampMs = 1_716_854_400_000L,
                    operationName = OperationName("telemetry.upload"),
                    outcome = OperationOutcomeKind.SUCCESS,
                )
            val stamp =
                TelemetryTraceStamp(
                    traceId = "00000000000000000000000000000001",
                    spanId = "0000000000000002",
                )
            val entity = outcome.toEntity().withTraceStamp(stamp)

            val result = emitter().emitBatch(listOf(entity))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals(stamp.traceId, stringAttr(log.attributes, "trace_id"))
            assertEquals(stamp.spanId, stringAttr(log.attributes, "span_id"))
            // ENC-1294: stamps never reach metric attributes.
            assertTrue(capturedCounters.isEmpty() || capturedCounters.all { !attributeKeys(it.attributes).contains("trace_id") })
        }

    @Test
    fun `all-zero trace stamp is never exported as correlation metadata`() =
        runTest {
            val outcome =
                OperationOutcome(
                    eventId = TelemetryEventId("evt-op-zero"),
                    timestampMs = 1_716_854_400_000L,
                    operationName = OperationName("telemetry.upload"),
                    outcome = OperationOutcomeKind.SUCCESS,
                )
            val zeroStamp =
                TelemetryTraceStamp(
                    traceId = "00000000000000000000000000000000",
                    spanId = "0000000000000000",
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity().withTraceStamp(zeroStamp)))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertFalse(attributeKeys(log.attributes).contains("trace_id"))
            assertFalse(attributeKeys(log.attributes).contains("span_id"))
        }

    @Test
    fun `tool outcome becomes a structured log record`() =
        runTest {
            val tool =
                ToolOutcome(
                    eventId = TelemetryEventId("evt-tool-1"),
                    timestampMs = 10L,
                    toolName = TelemetryToolName("web_search"),
                    latencyMs = 55L,
                    success = true,
                    provider = TelemetryProviderName("Tavily"),
                    modelId = null,
                )

            val result = emitter().emitBatch(listOf(tool.toEntity()))

            assertTrue(result.isSuccess)
            assertEquals(1, capturedLogs.size)
            val toolLog = capturedLogs[0]
            assertEquals(Severity.INFO, toolLog.severity)
            assertEquals("web_search", stringAttr(toolLog.attributes, "tool.name"))
            assertEquals("Tavily", stringAttr(toolLog.attributes, "provider"))
            assertEquals(true, toolLog.attributes.asMap()[AttributeKey.booleanKey("success")])
            assertFalse(attributeKeys(toolLog.attributes).contains("error.message"))
        }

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
                    eventId = TelemetryEventId("evt-tool-2"),
                    timestampMs = 30L,
                    toolName = TelemetryToolName("web_search"),
                    latencyMs = 55L,
                    success = true,
                    provider = TelemetryProviderName("Tavily"),
                    modelId = null,
                )

            withRecordingDebugLog { logging ->
                val result = emitter().emitBatch(listOf(legacy, tool.toEntity()))

                assertTrue(result.isSuccess)
                assertEquals(1, capturedLogs.size)
                assertEquals("TOOL_OUTCOME", capturedLogs.single().body)
                assertEquals(
                    listOf("OtelTelemetryEmitter" to "Dropping legacy telemetry event EXCEPTION_RECORD"),
                    logging.warningCalls,
                )
            }
        }

    @Test
    fun `provider metric becomes a real metric observation, not a log`() =
        runTest {
            val metric =
                ProviderMetric(
                    eventId = TelemetryEventId("evt-metric-1"),
                    timestampMs = 30L,
                    provider = TelemetryProviderName("Anthropic"),
                    metricName = TelemetryMetricName("cache_read_ratio"),
                    metricValue = 0.75,
                    severity = TelemetrySeverity.INFO,
                    baseUrl = TelemetryBaseUrl("https://api.anthropic.com"),
                )

            val result = emitter().emitBatch(listOf(metric.toEntity()))

            assertTrue(result.isSuccess)
            assertTrue(capturedLogs.isEmpty())
            assertEquals(1, capturedMetrics.size)
            val recorded = capturedMetrics.single()
            assertEquals(0.75, recorded.value, 1e-9)
            assertEquals("Anthropic", stringAttr(recorded.attributes, "provider"))
            assertEquals("cache_read_ratio", stringAttr(recorded.attributes, "metric.name"))
            assertEquals(OtelTelemetryEmitter.PROVIDER_METRIC_BUCKET_BOUNDARIES, capturedBucketBoundaries)
            assertTrue((capturedBucketBoundaries?.maxOrNull() ?: 0.0) >= 120_000.0)
            assertTrue(capturedBucketBoundaries.orEmpty().containsAll(listOf(15_000.0, 20_000.0, 30_000.0, 45_000.0, 60_000.0, 120_000.0)))
        }

    @Test
    fun `secrets in payload fields are scrubbed on the emit path`() =
        runTest {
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
            val allValues = log.attributes.asMap().values.joinToString(" ")
            assertFalse(allValues.contains("glc_eyJvIjoiMTIzNDU2In0="))
            assertFalse(allValues.contains("user@example.com"))
            assertFalse(attributeKeys(log.attributes).contains("error.message"))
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
                )
            val otelEmitter =
                OtelTelemetryEmitter(
                    tokenCache = tokenCache,
                    correlationProvider = correlationProvider,
                    loggerProvider = { fakeLogger() },
                    meterProvider = { fakeMeter() },
                    isSdkRegistered = { true },
                )
            val outcome =
                InferenceOutcome(
                    eventId = TelemetryEventId("evt-token-1"),
                    timestampMs = 60L,
                    provider = TelemetryProviderName("OpenAI"),
                    modelId = TelemetryModelId("gpt-test"),
                    latencyMs = 1L,
                    tokenCount = null,
                    costUsd = null,
                    success = true,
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
                    eventId = TelemetryEventId("evt-op-success"),
                    timestampMs = 70L,
                    operationName = OperationName("model.download"),
                    outcome = OperationOutcomeKind.SUCCESS,
                    latencyMs = 250L,
                    correlationId = CorrelationId("AB3D-EFGH"),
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
            assertEquals("install-hash-test-1", stringAttr(log.attributes, "enclave.install.id_hash"))
            assertEquals("1.2.3-test", stringAttr(log.attributes, "app.version"))
            assertEquals("AB3D-EFGH", stringAttr(log.attributes, "correlation.id"))
            val logKeys = attributeKeys(log.attributes)
            assertFalse(logKeys.contains("enclave.failure.class"))
            assertFalse(logKeys.contains("error.type"))
            assertFalse(logKeys.contains("error.message"))

            val counter = capturedCounters.single()
            assertEquals(1L, counter.value)
            assertEquals(setOf("operation.name", "operation.outcome"), attributeKeys(counter.attributes))
            assertEquals("model.download", stringAttr(counter.attributes, "operation.name"))
            assertEquals("success", stringAttr(counter.attributes, "operation.outcome"))
            val counterValues = counter.attributes.asMap().values.joinToString(" ")
            assertFalse(counterValues.contains("session-test-1"))
            assertFalse(counterValues.contains("install-hash-test-1"))
            assertFalse(counterValues.contains("AB3D-EFGH"))
        }

    @Test
    fun `decision trace becomes one log record with bounded attributes, scrubbed secret, and no counter`() =
        runTest {
            val outcome =
                DecisionTraceOutcome(
                    eventId = TelemetryEventId("evt-decision-1"),
                    timestampMs = 1_717_000_000_400L,
                    point = DecisionTracePoint.TURN_INPUTS,
                    surface = DecisionSurface.CHAT_TURN,
                    correlationId = CorrelationId("AB3D-EFGH"),
                    entitlementStateKind = EntitlementStateKind.ENTITLED,
                    cacAccess = CacAccess.Live,
                    configId = DecisionConfigId("cfg-1"),
                    modelId = TelemetryModelId("test-model"),
                    isLocal = false,
                    settled = true,
                    failureReason = DecisionFailureReason("failed user@example.com glc_eyJvIjoiMTIzNDU2In0="),
                    transitionCause = StateTransitionCause.VERDICT_ENTITLED,
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals("DECISION_TRACE_OUTCOME", log.body)
            assertEquals("TURN_INPUTS", stringAttr(log.attributes, "decision.point"))
            assertEquals("CHAT_TURN", stringAttr(log.attributes, "decision.surface"))
            assertEquals("ENTITLED", stringAttr(log.attributes, "decision.state"))
            assertEquals("Live", stringAttr(log.attributes, "decision.cac_access"))
            val allValues = log.attributes.asMap().values.joinToString(" ")
            assertFalse(allValues.contains("user@example.com"))
            assertFalse(allValues.contains("glc_eyJvIjoiMTIzNDU2In0="))
            assertTrue(capturedCounters.isEmpty())
            assertTrue(capturedMetrics.isEmpty())
        }

    @Test
    fun `expected operation failure emits WARN log and counter with exactly the allowed keys`() =
        runTest {
            val outcome =
                OperationOutcome(
                    eventId = TelemetryEventId("evt-op-expected"),
                    timestampMs = 80L,
                    operationName = OperationName("model.download"),
                    outcome = OperationOutcomeKind.FAILURE,
                    errorType = OperationErrorType.NETWORK_TIMEOUT,
                    latencyMs = 900L,
                    retryAttempt = 2,
                    isTerminal = false,
                    correlationId = CorrelationId("AB3D-EFGH"),
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals(Severity.WARN, log.severity)
            assertEquals("failure", stringAttr(log.attributes, "operation.outcome"))
            assertEquals("expected", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("network_timeout", stringAttr(log.attributes, "error.type"))
            assertFalse(attributeKeys(log.attributes).contains("error.message"))
            assertEquals(900L, log.attributes.asMap()[AttributeKey.longKey("latency.ms")])
            assertEquals(2L, log.attributes.asMap()[AttributeKey.longKey("retry.attempt")])
            assertEquals(false, log.attributes.asMap()[AttributeKey.booleanKey("is.terminal")])
            assertEquals("AB3D-EFGH", stringAttr(log.attributes, "correlation.id"))

            val counter = capturedCounters.single()
            assertEquals(1L, counter.value)
            assertEquals(
                setOf("operation.name", "operation.outcome", "enclave.failure.class", "error.type"),
                attributeKeys(counter.attributes),
            )
            assertEquals("expected", stringAttr(counter.attributes, "enclave.failure.class"))
            assertEquals("network_timeout", stringAttr(counter.attributes, "error.type"))
        }

    @Test
    fun `exceptional operation failure emits ERROR log and exceptional counter`() =
        runTest {
            val outcome =
                OperationOutcome(
                    eventId = TelemetryEventId("evt-op-exceptional"),
                    timestampMs = 90L,
                    operationName = OperationName("cloud.sync"),
                    outcome = OperationOutcomeKind.FAILURE,
                    errorType = OperationErrorType.UNEXPECTED_FAILURE,
                    isTerminal = true,
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals(Severity.ERROR, log.severity)
            assertEquals("exceptional", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("unexpected_failure", stringAttr(log.attributes, "error.type"))
            assertEquals(true, log.attributes.asMap()[AttributeKey.booleanKey("is.terminal")])
            assertFalse(attributeKeys(log.attributes).contains("correlation.id"))
            assertFalse(attributeKeys(log.attributes).contains("error.message"))

            val counter = capturedCounters.single()
            assertEquals("exceptional", stringAttr(counter.attributes, "enclave.failure.class"))
            assertEquals(
                setOf("operation.name", "operation.outcome", "enclave.failure.class", "error.type"),
                attributeKeys(counter.attributes),
            )
        }

    @Test
    fun `legacy operation error message is ignored and scrubbed on the emit path`() =
        runTest {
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
            val logValues = log.attributes.asMap().values.joinToString(" ")
            assertFalse(logValues.contains("glc_eyJvIjoiMTIzNDU2In0="))
            assertFalse(logValues.contains("user@example.com"))
            assertFalse(attributeKeys(log.attributes).contains("error.message"))
            val emittedPayload = stringAttr(log.attributes, "enclave.event.payload").toString()
            assertFalse(emittedPayload.contains("errorMessage"), emittedPayload)
            assertFalse(emittedPayload.contains("failureClass"), emittedPayload)
            val counter = capturedCounters.single()
            val counterValues = counter.attributes.asMap().values.joinToString(" ")
            assertFalse(counterValues.contains("glc_eyJvIjoiMTIzNDU2In0="))
            assertFalse(counterValues.contains("user@example.com"))
            assertFalse(counterValues.contains("AB3D-EFGH"))
        }

    @Test
    fun `inference failure without errorType fails closed to exceptional and unknown`() =
        runTest {
            val outcome =
                InferenceOutcome(
                    eventId = TelemetryEventId("evt-inf-defaults"),
                    timestampMs = 110L,
                    provider = TelemetryProviderName("OpenAI"),
                    modelId = TelemetryModelId("gpt-test"),
                    latencyMs = 10L,
                    tokenCount = null,
                    costUsd = null,
                    success = false,
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals("exceptional", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("unknown", stringAttr(log.attributes, "error.type"))
            assertEquals("session-test-1", stringAttr(log.attributes, "session.id"))
            assertEquals("install-hash-test-1", stringAttr(log.attributes, "enclave.install.id_hash"))
            assertEquals("1.2.3-test", stringAttr(log.attributes, "app.version"))
            assertFalse(attributeKeys(log.attributes).contains("correlation.id"))
            assertFalse(attributeKeys(log.attributes).contains("error.message"))
        }

    @Test
    fun `inference failure derives failure class from errorType`() =
        runTest {
            val outcome =
                InferenceOutcome(
                    eventId = TelemetryEventId("evt-inf-fields"),
                    timestampMs = 120L,
                    provider = TelemetryProviderName("OpenAI"),
                    modelId = TelemetryModelId("gpt-test"),
                    latencyMs = 10L,
                    tokenCount = null,
                    costUsd = null,
                    success = false,
                    errorType = OperationErrorType.NETWORK_TIMEOUT,
                )

            val result = emitter().emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals("expected", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("network_timeout", stringAttr(log.attributes, "error.type"))
            assertEquals("session-test-1", stringAttr(log.attributes, "session.id"))
            assertFalse(attributeKeys(log.attributes).contains("error.message"))
        }

    @Test
    fun `inference and tool successes omit failure attributes and error message`() =
        runTest {
            val inference =
                InferenceOutcome(
                    eventId = TelemetryEventId("evt-inf-ok"),
                    timestampMs = 130L,
                    provider = TelemetryProviderName("OpenAI"),
                    modelId = TelemetryModelId("gpt-test"),
                    latencyMs = 10L,
                    tokenCount = 1,
                    costUsd = null,
                    success = true,
                )
            val tool =
                ToolOutcome(
                    eventId = TelemetryEventId("evt-tool-ok"),
                    timestampMs = 140L,
                    toolName = TelemetryToolName("web_search"),
                    latencyMs = 5L,
                    success = true,
                )

            val result = emitter().emitBatch(listOf(inference.toEntity(), tool.toEntity()))

            assertTrue(result.isSuccess)
            assertEquals(2, capturedLogs.size)
            capturedLogs.forEach { log ->
                val keys = attributeKeys(log.attributes)
                assertFalse(keys.contains("enclave.failure.class"))
                assertFalse(keys.contains("error.type"))
                assertFalse(keys.contains("error.message"))
                assertEquals("session-test-1", stringAttr(log.attributes, "session.id"))
                assertEquals("install-hash-test-1", stringAttr(log.attributes, "enclave.install.id_hash"))
                assertEquals("1.2.3-test", stringAttr(log.attributes, "app.version"))
            }
        }

    @Test
    fun `tool failure without errorType fails closed to exceptional and unknown`() =
        runTest {
            val tool =
                ToolOutcome(
                    eventId = TelemetryEventId("evt-tool-defaults"),
                    timestampMs = 150L,
                    toolName = TelemetryToolName("web_search"),
                    latencyMs = 5L,
                    success = false,
                )

            val result = emitter().emitBatch(listOf(tool.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals("exceptional", stringAttr(log.attributes, "enclave.failure.class"))
            assertEquals("unknown", stringAttr(log.attributes, "error.type"))
            assertEquals("session-test-1", stringAttr(log.attributes, "session.id"))
            assertEquals("1.2.3-test", stringAttr(log.attributes, "app.version"))
            assertFalse(attributeKeys(log.attributes).contains("error.message"))
        }

    @Test
    fun `emitBatch reports failure when no SDK is registered globally`() =
        runTest {
            // Default providers read the real global SDK; no test (or app
            // code) registers one in this JVM, so the global is the no-op.
            val defaultEmitter =
                OtelTelemetryEmitter(
                    tokenCache = FirebaseIdTokenCache(FirebaseIdTokenProvider { "cached-token" }),
                    correlationProvider = correlationProvider,
                )
            val outcome =
                InferenceOutcome(
                    eventId = TelemetryEventId("evt-noop-sdk"),
                    timestampMs = 1_716_854_400_000L,
                    provider = TelemetryProviderName("OpenAI"),
                    modelId = TelemetryModelId("gpt-test"),
                    latencyMs = 1L,
                    tokenCount = null,
                    costUsd = null,
                    success = true,
                )

            val result = defaultEmitter.emitBatch(listOf(outcome.toEntity()))

            assertTrue(result.isFailure)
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
                )
            val failingEmitter =
                OtelTelemetryEmitter(
                    tokenCache = tokenCache,
                    correlationProvider = correlationProvider,
                    loggerProvider = { fakeLogger() },
                    meterProvider = { throw IllegalStateException("meter boom") },
                    isSdkRegistered = { true },
                )

            withRecordingDebugLog { logging ->
                val result =
                    failingEmitter.recordOutboxDropped(
                        count = 2,
                        reason = OutboxDropReason.STALE_PAST_LOKI_HORIZON,
                        refreshToken = false,
                    )

                assertTrue(result.isFailure)
                assertEquals(0, refreshCalls)
                assertTrue(logging.warningCalls.isEmpty())
            }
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

    @Test
    fun `exceptional operation outcome emits exception attributes on log only, not counter`() =
        runTest {
            val exceptional =
                OperationOutcome(
                    eventId = TelemetryEventId("evt-op-ex-emit"),
                    timestampMs = 100L,
                    operationName = OperationName("settings.github.connection.load"),
                    outcome = OperationOutcomeKind.FAILURE,
                    errorType = OperationErrorType.UNEXPECTED_FAILURE,
                    exceptionClass = TelemetryExceptionClass("java.lang.IllegalStateException"),
                    exceptionMessage = TelemetryExceptionMessage("failed token=glc_eyJvIjoiMTIzNDU2In0="),
                )

            val result = emitter().emitBatch(listOf(exceptional.toEntity()))

            assertTrue(result.isSuccess)
            val log = capturedLogs.single()
            assertEquals("java.lang.IllegalStateException", stringAttr(log.attributes, "exception.type"))
            val emittedMsg = stringAttr(log.attributes, "exception.message")?.toString().orEmpty()
            assertTrue(emittedMsg.contains("failed "))
            assertFalse(emittedMsg.contains("glc_eyJvIjoiMTIzNDU2In0="))
            val counterKeys = attributeKeys(capturedCounters.single().attributes)
            assertFalse(counterKeys.contains("exception.type"))
            assertFalse(counterKeys.contains("exception.message"))
        }
}
