package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.TelemetryDecodeResult
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.decode
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.encodeDecisionTraceOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.encodeInferenceOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.encodeOperationOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.encodeProviderMetric
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.encodeToolOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.redactDecisionTraceOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.redactInferenceOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.redactOperationOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.redactProviderMetric
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.redactToolOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.traceStamp
import com.browntowndev.enclave.core.infrastructure.data.telemetry.StartedTelemetrySpan
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetrySpanRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryTraceParent
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.OutcomeFailureReason
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.SpanAttribute
import com.browntowndev.enclave.domain.model.telemetry.SpanKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import io.opentelemetry.api.GlobalOpenTelemetry
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.api.common.AttributesBuilder
import io.opentelemetry.api.logs.Logger
import io.opentelemetry.api.logs.Severity
import io.opentelemetry.api.metrics.DoubleHistogram
import io.opentelemetry.api.metrics.LongCounter
import io.opentelemetry.api.metrics.Meter
import io.opentelemetry.api.metrics.MeterProvider
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanContext
import io.opentelemetry.api.trace.SpanKind as OtelSpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.api.trace.TraceFlags
import io.opentelemetry.api.trace.TraceState
import io.opentelemetry.api.trace.TracerProvider
import io.opentelemetry.context.Context
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.time.Instant
import javax.inject.Singleton

/**
 * Emits outbox telemetry events through the OpenTelemetry SDK (ENC-313),
 * replacing the hand-rolled OTLP JSON encoder + OkHttp transport.
 *
 * Inference/tool outcomes become log records with structured
 * attributes (provider, model, tool, success, error) at the domain
 * record's own severity — expected failures stay outcome values, never
 * reclassified here. Operation outcomes are dual-signal (log record plus
 * a low-cardinality outcome counter, ENC-840). Provider metrics become
 * real metric observations on the metrics signal. Payloads were redacted
 * when written to the outbox;
 * every string emitted here is scrubbed again before it leaves the device.
 *
 * Delivery past this point is the SDK's (disk-buffered export to the
 * ENC-482 `otelProxy` function), so a successful emit means a real SDK
 * has accepted the record, and the worker may delete the outbox rows.
 * When no SDK is registered globally (dark build, or SDK init skipped
 * or failed in `OtelSdkInitializer`), the global providers are no-ops
 * that accept records and drop them silently; emits then report
 * failure instead, so the upload adapter retains the Room rows.
 */
@Singleton
class OtelTelemetryEmitter(
    private val tokenCache: FirebaseIdTokenCache,
    private val correlationProvider: TelemetryCorrelationProviderPort,
    private val loggerProvider: () -> Logger = {
        GlobalOpenTelemetry
            .get()
            .getLogsBridge()
            .loggerBuilder(INSTRUMENTATION_SCOPE_NAME)
            .build()
    },
    private val meterProvider: () -> Meter = {
        GlobalOpenTelemetry.get().getMeter(INSTRUMENTATION_SCOPE_NAME)
    },
    // The global meter provider is the no-op singleton until a real SDK
    // is registered (dark build, or init skipped/failed upstream).
    private val isSdkRegistered: () -> Boolean = {
        GlobalOpenTelemetry.getMeterProvider() !== MeterProvider.noop()
    },
) : TelemetryOtelEmitter {
    private val helpersDelegate = OtelTelemetryEmitterHelpersDelegate()
    private val delegate =
        OtelTelemetryEmitterEmitDelegate(
            correlationProvider = correlationProvider,
            helpersDelegate = helpersDelegate,
        )

    override suspend fun emitBatch(events: List<TelemetryEventEntity>): Result<Unit> {
        if (events.isEmpty()) {
            return Result.success(Unit)
        }
        if (!isSdkRegistered()) {
            return delegate.failureResult(IllegalStateException(SDK_NOT_REGISTERED_MESSAGE))
        }
        return try {
            tokenCache.refresh()
            val logger = loggerProvider()
            val instruments = BatchInstruments(meterProvider)
            events.forEach { entity -> delegate.emitEntity(entity = entity, logger = logger, instruments = instruments) }
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            delegate.failureResult(error)
        }
    }

    override suspend fun recordOutboxDropped(
        count: Int,
        reason: OutboxDropReason,
        refreshToken: Boolean,
    ): Result<Unit> {
        if (count <= 0) {
            return Result.success(Unit)
        }
        if (!isSdkRegistered()) {
            return delegate.scrubbedFailureResult(IllegalStateException(SDK_NOT_REGISTERED_MESSAGE))
        }
        return try {
            if (refreshToken) {
                tokenCache.refresh()
            }
            val counter =
                meterProvider()
                    .counterBuilder(OUTBOX_DROPPED_INSTRUMENT)
                    .setUnit("1")
                    .setDescription("Enclave telemetry outbox records dropped")
                    .build()
            val attributes =
                Attributes
                    .builder()
                    .put(AttributeKey.stringKey("drop.reason"), reason.code)
                    .put(AttributeKey.stringKey("drop.source"), OutboxDropSource.CLIENT.code)
                    .build()
            counter.add(count.toLong(), attributes)
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Caller (TelemetryUploadAdapter) owns warning logging so failures are logged once.
            delegate.scrubbedFailureResult(error)
        }
    }

    companion object {
        const val INSTRUMENTATION_SCOPE_NAME = "com.browntowndev.enclave.telemetry"
        const val PROVIDER_METRIC_INSTRUMENT = "enclave.provider.metric"
        const val OPERATION_OUTCOMES_INSTRUMENT = "enclave.operation.outcomes"
        const val OUTBOX_DROPPED_INSTRUMENT = "enclave.telemetry.outbox.dropped"
        const val SDK_NOT_REGISTERED_MESSAGE = "OpenTelemetry SDK is not registered"

        // Explicit buckets covering sub-100ms ratios/rates and real inference
        // latencies past the 10s OTel default cap (13s–43s observed, ENC-1321).
        val PROVIDER_METRIC_BUCKET_BOUNDARIES: List<Double> =
            listOf(
                0.0, 5.0, 10.0, 25.0, 50.0, 75.0, 100.0, 250.0, 500.0,
                750.0, 1_000.0, 2_500.0, 5_000.0, 7_500.0, 10_000.0,
                15_000.0, 20_000.0, 30_000.0, 45_000.0, 60_000.0, 120_000.0,
            )

        // Bounded dot-separated segments (e.g. `model.download`); anything
        // else (URLs, paths, user input) collapses to the fallback on the
        // counter so it cannot create unbounded metric series (ENC-840).
    }
}

/**
 * Lazily built SDK instruments for one batch: each is created on first
 * use only, exactly as the inline `?: build` cache did before.
 */
internal class BatchInstruments(
    private val meterProvider: () -> Meter,
) {
    val operationCounter: LongCounter by lazy {
        meterProvider()
            .counterBuilder(OtelTelemetryEmitter.OPERATION_OUTCOMES_INSTRUMENT)
            .setUnit("1")
            .setDescription("Enclave operation outcomes")
            .build()
    }

    val histogram: DoubleHistogram by lazy {
        meterProvider()
            .histogramBuilder(OtelTelemetryEmitter.PROVIDER_METRIC_INSTRUMENT)
            .setUnit("1")
            .setDescription("Enclave provider metric observations")
            .setExplicitBucketBoundariesAdvice(OtelTelemetryEmitter.PROVIDER_METRIC_BUCKET_BOUNDARIES)
            .build()
    }
}

internal const val TAG = "OtelTelemetryEmitter"

internal val OPERATION_NAME_PATTERN = Regex("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*$")

internal const val UNKNOWN_OPERATION_NAME = "unknown"

/**
 * The dimensions shared by the operation log record and its counter:
 * the counter is this subset minus the log-only high-cardinality
 * fields (error.message, latency, correlation), kept single-sourced
 * here so the two signals cannot drift (ENC-840).
 */
internal fun AttributesBuilder.putOperationDimensions(
    outcome: OperationOutcome,
    isFailure: Boolean,
    failureCode: String?,
    operationName: String,
) {
    put(AttributeKey.stringKey("operation.name"), operationName)
    put(AttributeKey.stringKey("operation.outcome"), outcome.outcome.code)
    if (isFailure) {
        put(AttributeKey.stringKey("enclave.failure.class"), failureCode.orEmpty())
        outcome.errorType?.let {
            put(AttributeKey.stringKey("error.type"), it.code)
        }
    }
}

internal class OtelTelemetryEmitterHelpersDelegate {
    fun boundedOperationName(scrubbedName: String): String =
        if (OPERATION_NAME_PATTERN.matches(scrubbedName)) scrubbedName else UNKNOWN_OPERATION_NAME

    fun failureClassCode(failureClass: FailureClassification?): String =
        when (failureClass) {
            FailureClassification.EXPECTED -> "expected"
            else -> "exceptional"
        }

    fun sanitizedPayloadJson(event: TelemetryEvent): String =
        when (event) {
            is InferenceOutcome -> encodeInferenceOutcome(redactInferenceOutcome(event))
            is ToolOutcome -> encodeToolOutcome(redactToolOutcome(event))
            is OperationOutcome -> encodeOperationOutcome(redactOperationOutcome(event))
            is ProviderMetric -> encodeProviderMetric(redactProviderMetric(event))
            is DecisionTraceOutcome -> encodeDecisionTraceOutcome(redactDecisionTraceOutcome(event))
        }

    fun recordedSeverity(entity: TelemetryEventEntity): TelemetrySeverity =
        runCatching { TelemetrySeverity.valueOf(entity.severity.uppercase()) }
            .getOrDefault(TelemetrySeverity.ERROR)

    fun emitLog(
        entity: TelemetryEventEntity,
        severity: TelemetrySeverity,
        logger: Logger,
        attributes: Attributes,
    ) {
        logger
            .logRecordBuilder()
            .setTimestamp(Instant.ofEpochMilli(entity.timestampMs))
            .setSeverity(severityNumber(severity))
            .setBody(entity.eventType)
            .setAllAttributes(attributes)
            .emit()
    }

    fun baseAttributes(
        entity: TelemetryEventEntity,
        correlation: TelemetryCorrelationContext,
        sanitizedPayload: String,
    ): AttributesBuilder =
        Attributes
            .builder()
            .put(AttributeKey.stringKey("enclave.event.id"), entity.id)
            .put(AttributeKey.stringKey("enclave.event.type"), entity.eventType)
            .put(AttributeKey.stringKey("enclave.event.payload"), scrub(sanitizedPayload))
            .put(AttributeKey.stringKey(TelemetryCorrelationAttributes.SESSION_ID), scrub(correlation.sessionId))
            .put(
                AttributeKey.stringKey(TelemetryCorrelationAttributes.INSTALL_ID_HASH),
                scrub(correlation.installIdHash),
            ).put(AttributeKey.stringKey(TelemetryCorrelationAttributes.APP_VERSION), scrub(correlation.appVersion))
            .applyTraceStamp(entity)

    /**
     * ENC-1294: rows emitted inside a `Telemetry.trace` block carry the
     * span's ids as `trace_id`/`span_id` structured metadata so Loki
     * records correlate with Tempo spans by trace. Log-only: metric
     * attributes stay on their strict allowlist.
     */
    private fun AttributesBuilder.applyTraceStamp(entity: TelemetryEventEntity): AttributesBuilder {
        // Ids are validated lowercase hex (see TelemetryEventMappers.traceStamp);
        // scrubbing them would redact all-digit span ids as card numbers.
        entity.traceStamp()?.let { stamp ->
            put(AttributeKey.stringKey("trace_id"), stamp.traceId)
            put(AttributeKey.stringKey("span_id"), stamp.spanId)
        }
        return this
    }

    @Suppress("MagicNumber")
    fun severityNumber(severity: TelemetrySeverity): Severity =
        when (severity) {
            TelemetrySeverity.DEBUG -> Severity.DEBUG
            TelemetrySeverity.INFO -> Severity.INFO
            TelemetrySeverity.WARNING -> Severity.WARN
            TelemetrySeverity.ERROR -> Severity.ERROR
        }

    fun scrub(value: String?): String = TelemetryPiiScrubber.scrub(value).orEmpty()
}

internal class OtelTelemetryEmitterEmitDelegate(
    private val correlationProvider: TelemetryCorrelationProviderPort,
    private val helpersDelegate: OtelTelemetryEmitterHelpersDelegate,
) {
    fun emitEntity(
        entity: TelemetryEventEntity,
        logger: Logger,
        instruments: BatchInstruments,
    ) {
        try {
            when (val decoded = entity.decode()) {
                // ENC-281: legacy exception-record rows (written before
                // the OTLP path was deleted) are consumed and dropped
                // here; the batch still succeeds and the upload
                // adapter deletes the row with the rest of the batch.
                TelemetryDecodeResult.LegacyDrop ->
                    DebugLog.w(TAG, "Dropping legacy telemetry event ${entity.eventType}")

                is TelemetryDecodeResult.Decoded ->
                    emitDecoded(entity = entity, event = decoded.event, logger = logger, instruments = instruments)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            emitFallback(entity, logger, error)
        }
    }

    fun emitDecoded(
        entity: TelemetryEventEntity,
        event: TelemetryEvent,
        logger: Logger,
        instruments: BatchInstruments,
    ) {
        when (event) {
            is InferenceOutcome -> emitInferenceOutcome(entity, event, logger)
            is ToolOutcome -> emitToolOutcome(entity, event, logger)
            is OperationOutcome ->
                emitOperationOutcome(
                    entity = entity,
                    outcome = event,
                    logger = logger,
                    counter = instruments.operationCounter,
                )
            is ProviderMetric -> recordProviderMetric(event, instruments.histogram)
            is DecisionTraceOutcome ->
                emitDecisionTraceOutcomeLog(
                    entity = entity,
                    outcome = event,
                    logger = logger,
                    helpersDelegate = helpersDelegate,
                    correlation = correlationProvider.correlationContext(),
                )
        }
    }

    /**
     * The outcome tail shared by the inference and tool log records
     * (ENC-942): latency, success, and — on failure only — the derived
     * failure classification and bounded error type. Free-form error
     * messages are no longer emitted (ENC-1283).
     * Kept in this file so no other file needs the Otel SDK types.
     */
    private fun AttributesBuilder.putOutcomeTail(
        latencyMs: Long,
        success: Boolean,
        effectiveFailureClass: FailureClassification?,
        errorType: OperationErrorType?,
    ) {
        put(AttributeKey.longKey("latency.ms"), latencyMs)
        put(AttributeKey.booleanKey("success"), success)
        if (!success) {
            put(
                AttributeKey.stringKey("enclave.failure.class"),
                helpersDelegate.failureClassCode(effectiveFailureClass),
            )
            put(
                AttributeKey.stringKey("error.type"),
                (errorType ?: OperationErrorType.UNKNOWN).code,
            )
        }
    }

    fun emitInferenceOutcome(
        entity: TelemetryEventEntity,
        outcome: InferenceOutcome,
        logger: Logger,
    ) {
        val attributes =
            helpersDelegate
                .baseAttributes(
                    entity,
                    correlationProvider.correlationContext(),
                    helpersDelegate.sanitizedPayloadJson(outcome),
                ).apply {
                put(AttributeKey.stringKey("provider"), helpersDelegate.scrub(outcome.provider.value))
                put(AttributeKey.stringKey("model.id"), helpersDelegate.scrub(outcome.modelId.value))
                outcome.tokenCount?.let { put(AttributeKey.longKey("token.count"), it.toLong()) }
                outcome.costUsd?.let { put(AttributeKey.doubleKey("cost.usd"), it.toDouble()) }
                putOutcomeTail(
                    latencyMs = outcome.latencyMs,
                    success = outcome.success,
                    effectiveFailureClass = outcome.effectiveFailureClass,
                    errorType = outcome.errorType,
                )
            }
        helpersDelegate.emitLog(entity, outcome.severity, logger, attributes.build())
    }

    fun emitToolOutcome(
        entity: TelemetryEventEntity,
        outcome: ToolOutcome,
        logger: Logger,
    ) {
        val attributes =
            helpersDelegate
                .baseAttributes(
                    entity,
                    correlationProvider.correlationContext(),
                    helpersDelegate.sanitizedPayloadJson(outcome),
                ).apply {
                put(AttributeKey.stringKey("tool.name"), helpersDelegate.scrub(outcome.toolName.value))
                outcome.provider?.let { put(AttributeKey.stringKey("provider"), helpersDelegate.scrub(it.value)) }
                outcome.modelId?.let { put(AttributeKey.stringKey("model.id"), helpersDelegate.scrub(it.value)) }
                putOutcomeTail(
                    latencyMs = outcome.latencyMs,
                    success = outcome.success,
                    effectiveFailureClass = outcome.effectiveFailureClass,
                    errorType = outcome.errorType,
                )
            }
        helpersDelegate.emitLog(entity, outcome.severity, logger, attributes.build())
    }

    /**
     * Dual-signal emission (ENC-840): a structured log record for support
     * drill-down (correlation attributes) plus one
     * low-cardinality counter observation for failure-rate alerting. The
     * counter carries ONLY operation.name / operation.outcome and, on
     * failure, enclave.failure.class / error.type — never
     * session, correlation or install values. Both signals fire for
     * successes and failures so rates have denominators.
     */
    fun emitOperationOutcome(
        entity: TelemetryEventEntity,
        outcome: OperationOutcome,
        logger: Logger,
        counter: LongCounter,
    ) {
        val isFailure = outcome.outcome == OperationOutcomeKind.FAILURE
        val failureCode = if (isFailure) helpersDelegate.failureClassCode(outcome.effectiveFailureClass) else null
        val logOperationName = helpersDelegate.scrub(outcome.operationName.value)
        // ENC-840: prefer correlation captured at persist time; rows written
        // before capture existed fall back to the live provider context.
        val live = correlationProvider.correlationContext()
        val correlation =
            TelemetryCorrelationContext(
                sessionId = outcome.sessionId?.value?.takeIf { it.isNotBlank() } ?: live.sessionId,
                installIdHash = outcome.installIdHash?.value?.takeIf { it.isNotBlank() } ?: live.installIdHash,
                appVersion = outcome.appVersion?.value?.takeIf { it.isNotBlank() } ?: live.appVersion,
            )
        val attributes =
            helpersDelegate
                .baseAttributes(entity, correlation, helpersDelegate.sanitizedPayloadJson(outcome))
                .apply {
                putOperationDimensions(outcome, isFailure, failureCode, logOperationName)
                outcome.latencyMs?.let { put(AttributeKey.longKey("latency.ms"), it) }
                outcome.retryAttempt?.let {
                    put(AttributeKey.longKey("retry.attempt"), it.toLong())
                }
                outcome.isTerminal?.let { put(AttributeKey.booleanKey("is.terminal"), it) }
                outcome.correlationId?.let {
                    put(AttributeKey.stringKey(TelemetryCorrelationAttributes.CORRELATION_ID), helpersDelegate.scrub(it.value))
                }
                if (outcome.effectiveFailureClass == FailureClassification.EXCEPTIONAL) {
                    outcome.exceptionClass?.let {
                        put(AttributeKey.stringKey("exception.type"), helpersDelegate.scrub(it.value))
                    }
                    outcome.exceptionMessage?.let {
                        put(
                            AttributeKey.stringKey("exception.message"),
                            helpersDelegate.scrub(it.value).take(TelemetryPiiScrubber.MAX_EXCEPTION_MESSAGE_CHARS),
                        )
                    }
                }
            }
        helpersDelegate.emitLog(entity, outcome.severity, logger, attributes.build())
        // The counter is exactly the shared dimensions with a bounded
        // operation.name, so a non-conforming caller value cannot explode
        // metric cardinality; the scrubbed original stays on the log.
        val counterAttributes =
            Attributes
                .builder()
                .apply {
                    putOperationDimensions(
                        outcome,
                        isFailure,
                        failureCode,
                        helpersDelegate.boundedOperationName(logOperationName),
                    )
                }.build()
        counter.add(1L, counterAttributes)
    }

    fun recordProviderMetric(
        metric: ProviderMetric,
        histogram: DoubleHistogram,
    ) {
        val attributes =
            Attributes
                .builder()
                .put(AttributeKey.stringKey("provider"), helpersDelegate.scrub(metric.provider.value))
                .put(AttributeKey.stringKey("metric.name"), helpersDelegate.scrub(metric.metricName.value))
                .apply {
                    metric.baseUrl?.let { put(AttributeKey.stringKey("base.url"), helpersDelegate.scrub(it.value)) }
                }.build()
        histogram.record(metric.metricValue, attributes)
    }

    fun emitFallback(
        entity: TelemetryEventEntity,
        logger: Logger,
        error: Exception,
    ) {
        // Re-emit without raw entity.payloadJson so malformed legacy rows cannot leak removed keys.
        val attributes =
            helpersDelegate.baseAttributes(entity, correlationProvider.correlationContext(), "{}").apply {
                put(AttributeKey.stringKey("enclave.emit.error"), helpersDelegate.scrub(error.message))
            }
        helpersDelegate.emitLog(entity, helpersDelegate.recordedSeverity(entity), logger, attributes.build())
    }

    fun scrubbedFailureResult(error: Throwable): Result<Unit> {
        val scrubbedError = TelemetryPiiScrubber.scrub(error.message).orEmpty()
        return Result.failure(
            IOException(
                scrubbedError.ifBlank { "Telemetry emit failed" },
                TelemetryPiiScrubber.sanitizeThrowable(error),
            ),
        )
    }

    fun failureResult(error: Throwable): Result<Unit> {
        val scrubbedError = TelemetryPiiScrubber.scrub(error.message).orEmpty()
        DebugLog.w(
            TAG,
            "Telemetry emit failed with error: $scrubbedError",
        )
        return scrubbedFailureResult(error)
    }
}

/**
 * Production [TelemetrySpanRecorder] backed by the OpenTelemetry SDK
 * tracer (ENC-1294). Lives here so `io.opentelemetry.*` imports stay
 * inside the allowlisted emitter/bootstrap files; callers only ever see
 * the sealed [TraceSpan] vocabulary. Finished spans persist through the
 * SDK disk buffer and export via `otelProxy` `/v1/traces`. Expected
 * failures are marked with bounded attributes only — exceptions are
 * never recorded on the span.
 */
internal class OtelTelemetrySpanRecorder(
    private val tracerProvider: () -> TracerProvider = {
        GlobalOpenTelemetry.getTracerProvider()
    },
) : TelemetrySpanRecorder {
    override fun start(
        span: TraceSpan,
        parent: TelemetryTraceParent?,
    ): StartedTelemetrySpan {
        val builder =
            tracerProvider()
                .get(OtelTelemetryEmitter.INSTRUMENTATION_SCOPE_NAME)
                .spanBuilder(span.kind.wireName)
                .setSpanKind(span.kind.toOtelSpanKind())
        if (parent != null) {
            val parentContext =
                SpanContext.create(parent.traceId, parent.spanId, TraceFlags.getSampled(), TraceState.getDefault())
            builder.setParent(Context.root().with(Span.wrap(parentContext)))
        }
        val otelSpan = builder.startSpan()
        val hasOutcomeAttribute = span.attributes.any { it is SpanAttribute.Outcome }
        span.attributes.forEach { attribute -> otelSpan.setSpanAttribute(attribute) }
        return OtelStartedTelemetrySpan(otelSpan = otelSpan, hasOutcomeAttribute = hasOutcomeAttribute)
    }

    private fun Span.setSpanAttribute(attribute: SpanAttribute) {
        when (attribute) {
            is SpanAttribute.Operation ->
                setAttribute(AttributeKey.stringKey("operation.name"), scrub(attribute.name.value))
            is SpanAttribute.Provider ->
                setAttribute(AttributeKey.stringKey("provider"), scrub(attribute.name.value))
            is SpanAttribute.Model ->
                setAttribute(AttributeKey.stringKey("model.id"), scrub(attribute.id.value))
            is SpanAttribute.Outcome ->
                setAttribute(AttributeKey.stringKey("operation.outcome"), attribute.kind.code)
            is SpanAttribute.ErrorType ->
                setAttribute(AttributeKey.stringKey("error.type"), attribute.type.code)
            is SpanAttribute.LatencyMs ->
                setAttribute(AttributeKey.longKey("latency.ms"), attribute.value)
            is SpanAttribute.RetryAttempt ->
                setAttribute(AttributeKey.longKey("retry.attempt"), attribute.value.toLong())
            is SpanAttribute.TokenCount ->
                setAttribute(AttributeKey.longKey("token.count"), attribute.value.toLong())
            is SpanAttribute.IsTerminal ->
                setAttribute(AttributeKey.booleanKey("is.terminal"), attribute.value)
        }
    }

    private fun scrub(value: String?): String = TelemetryPiiScrubber.scrub(value).orEmpty()
}

private class OtelStartedTelemetrySpan(
    private val otelSpan: Span,
    private val hasOutcomeAttribute: Boolean,
) : StartedTelemetrySpan {
    override val traceId: String = otelSpan.spanContext.traceId
    override val spanId: String = otelSpan.spanContext.spanId

    private var failed = false

    override fun markFailure(reason: OutcomeFailureReason) {
        if (failed) return
        failed = true
        otelSpan.setAttribute(AttributeKey.stringKey("operation.outcome"), OperationOutcomeKind.FAILURE.code)
        otelSpan.setAttribute(AttributeKey.stringKey("error.type"), reason.errorType.code)
        otelSpan.setStatus(StatusCode.ERROR)
    }

    override fun end() {
        if (!failed && !hasOutcomeAttribute) {
            otelSpan.setAttribute(AttributeKey.stringKey("operation.outcome"), OperationOutcomeKind.SUCCESS.code)
        }
        otelSpan.end()
    }

    override fun endCancelled() {
        // Cancellation is neither success nor failure: end without an
        // outcome stamp (a prior in-block failure mark still stands).
        otelSpan.end()
    }
}

private fun SpanKind.toOtelSpanKind(): OtelSpanKind =
    when (this) {
        SpanKind.AGENT_TURN -> OtelSpanKind.INTERNAL
        SpanKind.PROXY_REQUEST -> OtelSpanKind.CLIENT
        SpanKind.OUTBOX_FLUSH -> OtelSpanKind.INTERNAL
    }

private fun AttributesBuilder.putDecisionIdentity(outcome: DecisionTraceOutcome) {
    put(AttributeKey.stringKey("decision.point"), outcome.point.name)
    put(AttributeKey.stringKey("decision.surface"), outcome.surface.name)
    outcome.correlationId?.let {
        put(AttributeKey.stringKey(TelemetryCorrelationAttributes.CORRELATION_ID), TelemetryPiiScrubber.scrub(it.value).orEmpty())
    }
    outcome.entitlementStateKind?.let { put(AttributeKey.stringKey("decision.state"), it.name) }
    outcome.previousStateKind?.let { put(AttributeKey.stringKey("decision.previous_state"), it.name) }
    outcome.transitionCause?.let { put(AttributeKey.stringKey("decision.cause"), it.name) }
}

private fun AttributesBuilder.putDecisionAccess(outcome: DecisionTraceOutcome) {
    outcome.cacAccess?.let { put(AttributeKey.stringKey("decision.cac_access"), it.name) }
    outcome.configId?.let { put(AttributeKey.stringKey("decision.config_id"), TelemetryPiiScrubber.scrub(it.value).orEmpty()) }
    outcome.modelId?.let { put(AttributeKey.stringKey("model.id"), TelemetryPiiScrubber.scrub(it.value).orEmpty()) }
    outcome.isLocal?.let { put(AttributeKey.booleanKey("decision.is_local"), it) }
    outcome.settled?.let { put(AttributeKey.booleanKey("decision.settled"), it) }
}

private fun AttributesBuilder.putDecisionVerdict(outcome: DecisionTraceOutcome) {
    outcome.trigger?.let { put(AttributeKey.stringKey("decision.trigger"), it.name) }
    outcome.generation?.let { put(AttributeKey.longKey("decision.generation"), it) }
    outcome.retryAttempt?.let { put(AttributeKey.longKey("retry.attempt"), it.toLong()) }
    outcome.latencyMs?.let { put(AttributeKey.longKey("latency.ms"), it) }
}

private fun AttributesBuilder.putDecisionOutcome(outcome: DecisionTraceOutcome) {
    outcome.failureReason?.let {
        put(AttributeKey.stringKey("decision.failure_reason"), TelemetryPiiScrubber.scrub(it.value).orEmpty())
    }
    outcome.graceOutcome?.let { put(AttributeKey.stringKey("decision.grace"), it.name) }
    outcome.denialKind?.let { put(AttributeKey.stringKey("decision.denial"), it.name) }
}

/**
 * Log-only decision trace emission (ENC-1354): one structured log
 * record with bounded decision attributes and no counter, so trace
 * volume can never move alerting metrics.
 */
private fun emitDecisionTraceOutcomeLog(
    entity: TelemetryEventEntity,
    outcome: DecisionTraceOutcome,
    logger: Logger,
    helpersDelegate: OtelTelemetryEmitterHelpersDelegate,
    correlation: TelemetryCorrelationContext,
) {
    val attributes =
        helpersDelegate
            .baseAttributes(entity, correlation, helpersDelegate.sanitizedPayloadJson(outcome))
            .apply {
                putDecisionIdentity(outcome)
                putDecisionAccess(outcome)
                putDecisionVerdict(outcome)
                putDecisionOutcome(outcome)
            }
    helpersDelegate.emitLog(entity, outcome.severity, logger, attributes.build())
}
