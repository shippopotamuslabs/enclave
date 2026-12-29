package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.OutcomeFailureReason
import com.browntowndev.enclave.domain.model.telemetry.SpanAttribute
import com.browntowndev.enclave.domain.model.telemetry.SpanKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderName
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryTraceParent
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanBuilder
import io.opentelemetry.api.trace.SpanContext
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.api.trace.TraceFlags
import io.opentelemetry.api.trace.TraceState
import io.opentelemetry.api.trace.Tracer
import io.opentelemetry.api.trace.TracerProvider
import io.opentelemetry.context.Context
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy

/**
 * Adapter tests for [OtelTelemetrySpanRecorder] (ENC-1294): fake
 * TracerProvider/Span capture builder and span calls so attribute
 * mapping, kind mapping, parenting, failure marking, and end behavior
 * are pinned without the SDK.
 */
class OtelTelemetrySpanRecorderTest {
    private val spanContext: SpanContext =
        SpanContext.create(
            "00000000000000000000000000000001",
            "0000000000000002",
            TraceFlags.getSampled(),
            TraceState.getDefault(),
        )

    private class CapturingSpan {
        val attributes = linkedMapOf<String, Any?>()
        val calls = mutableListOf<String>()
        var status: StatusCode? = null
        var endCount: Int = 0
    }

    private class Harness {
        val span = CapturingSpan()
        var builderName: String? = null
        var builderKind: io.opentelemetry.api.trace.SpanKind? = null
        var parentContext: Context? = null
        lateinit var spanProxy: Span
    }

    private fun proxyOf(
        iface: Class<*>,
        handler: (String, Array<Any?>?) -> Any?,
    ): Any {
        val invocation =
            InvocationHandler { _, method, args ->
                when (method.name) {
                    "toString" -> "fake-${iface.simpleName}"
                    "hashCode" -> System.identityHashCode(iface)
                    "equals" -> false
                    else -> handler(method.name, args)
                }
            }
        return Proxy.newProxyInstance(iface.classLoader, arrayOf(iface), invocation)
    }

    private fun harness(): Pair<OtelTelemetrySpanRecorder, Harness> {
        val h = Harness()
        lateinit var span: Span
        span =
            proxyOf(Span::class.java) { method, args ->
                when (method) {
                    "getSpanContext" -> spanContext
                    "setAttribute" -> {
                        val key = args?.get(0) as io.opentelemetry.api.common.AttributeKey<*>
                        h.span.attributes[key.key] = args.getOrNull(1)
                        span
                    }
                    "setStatus" -> {
                        h.span.status = args?.get(0) as? StatusCode
                        span
                    }
                    "end" -> {
                        h.span.endCount++
                        null
                    }
                    else -> {
                        h.span.calls += method
                        null
                    }
                }
            } as Span
        h.spanProxy = span
        lateinit var builder: SpanBuilder
        builder =
            proxyOf(SpanBuilder::class.java) { method, args ->
                when (method) {
                    "setSpanKind" -> {
                        h.builderKind = args?.get(0) as? io.opentelemetry.api.trace.SpanKind
                        builder
                    }
                    "setParent" -> {
                        h.parentContext = args?.get(0) as? Context
                        builder
                    }
                    "startSpan" -> span
                    else -> builder
                }
            } as SpanBuilder
        val tracer =
            proxyOf(Tracer::class.java) { method, args ->
                when (method) {
                    "spanBuilder" -> {
                        h.builderName = args?.get(0) as? String
                        builder
                    }
                    else -> null
                }
            } as Tracer
        val provider =
            proxyOf(TracerProvider::class.java) { method, _ ->
                when (method) {
                    "get" -> tracer
                    else -> null
                }
            } as TracerProvider
        return OtelTelemetrySpanRecorder(tracerProvider = { provider }) to h
    }

    @Test
    fun `start maps kind wire name, otel span kind, parent, and all attribute subtypes`() {
        val (recorder, h) = harness()
        val parent = TelemetryTraceParent(traceId = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", spanId = "bbbbbbbbbbbbbbbb")

        recorder.start(
            span =
                TraceSpan(
                    kind = SpanKind.PROXY_REQUEST,
                    attributes =
                        listOf(
                            SpanAttribute.Operation(OperationName("proxy.request")),
                            SpanAttribute.Provider(TelemetryProviderName("OpenAI")),
                            SpanAttribute.Model(TelemetryModelId("gpt-4.1")),
                            SpanAttribute.LatencyMs(42L),
                            SpanAttribute.RetryAttempt(2),
                            SpanAttribute.TokenCount(7),
                            SpanAttribute.IsTerminal(true),
                        ),
                ),
            parent = parent,
        )

        assertEquals("proxy.request", h.builderName)
        assertEquals(io.opentelemetry.api.trace.SpanKind.CLIENT, h.builderKind)
        val parentSpanContext = h.parentContext?.let { Span.fromContext(it).spanContext }
        assertEquals(parent.traceId, parentSpanContext?.traceId)
        assertEquals(parent.spanId, parentSpanContext?.spanId)
        assertEquals("proxy.request", h.span.attributes["operation.name"])
        assertEquals("OpenAI", h.span.attributes["provider"])
        assertEquals("gpt-4.1", h.span.attributes["model.id"])
        assertEquals(42L, h.span.attributes["latency.ms"])
        assertEquals(2L, h.span.attributes["retry.attempt"])
        assertEquals(7L, h.span.attributes["token.count"])
        assertEquals(true, h.span.attributes["is.terminal"])
    }

    @Test
    fun `agent turn and outbox flush map to internal span kind`() {
        val (recorder, h) = harness()
        recorder.start(TraceSpan(SpanKind.AGENT_TURN))
        assertEquals(io.opentelemetry.api.trace.SpanKind.INTERNAL, h.builderKind)
        recorder.start(TraceSpan(SpanKind.OUTBOX_FLUSH))
        assertEquals(io.opentelemetry.api.trace.SpanKind.INTERNAL, h.builderKind)
    }

    @Test
    fun `markFailure stamps bounded failure attrs and error status, first mark wins, no exception recorded`() {
        val (recorder, h) = harness()
        val started = recorder.start(TraceSpan(SpanKind.PROXY_REQUEST))

        started.markFailure(OutcomeFailureReason(OperationErrorType.RATE_LIMITED))
        started.markFailure(OutcomeFailureReason(OperationErrorType.UNKNOWN))

        assertEquals("failure", h.span.attributes["operation.outcome"])
        assertEquals("rate_limited", h.span.attributes["error.type"])
        assertEquals(StatusCode.ERROR, h.span.status)
        assertFalse(h.span.calls.contains("recordException"))
    }

    @Test
    fun `end stamps success only when no outcome attribute was given`() {
        val (recorder, h) = harness()
        recorder.start(TraceSpan(SpanKind.AGENT_TURN)).end()
        assertEquals("success", h.span.attributes["operation.outcome"])
        assertEquals(1, h.span.endCount)

        val (recorder2, h2) = harness()
        recorder2.start(
            TraceSpan(
                kind = SpanKind.AGENT_TURN,
                attributes = listOf(SpanAttribute.Outcome(OperationOutcomeKind.FAILURE)),
            ),
        ).end()
        assertEquals("failure", h2.span.attributes["operation.outcome"])
        assertEquals(1, h2.span.endCount)
    }

    @Test
    fun `endCancelled ends without success stamp`() {
        val (recorder, h) = harness()
        recorder.start(TraceSpan(SpanKind.AGENT_TURN)).endCancelled()
        assertFalse(h.span.attributes.containsKey("operation.outcome"))
        assertEquals(1, h.span.endCount)
    }

    @Test
    fun `string attributes are scrubbed before reaching the span`() {
        val (recorder, h) = harness()
        recorder.start(
            TraceSpan(
                kind = SpanKind.AGENT_TURN,
                attributes =
                    listOf(
                        SpanAttribute.Operation(OperationName("token=glc_eyJvIjoiMTIzNDU2In0= user@example.com")),
                    ),
            ),
        )
        val value = h.span.attributes["operation.name"] as String
        assertFalse(value.contains("glc_eyJvIjoiMTIzNDU2In0="))
        assertFalse(value.contains("user@example.com"))
        assertTrue(value.isNotEmpty())
    }
}
