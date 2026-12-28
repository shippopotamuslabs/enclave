package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.TelemetryDecodeResult
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.decode
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.encodeInferenceOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.encodeOperationOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.encodeProviderMetric
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.encodeToolOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.redactInferenceOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.redactOperationOutcome
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.redactProviderMetric
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.redactToolOutcome
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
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
 * ENC-482 `otelProxy` function), so a successful emit means the SDK has
 * accepted the record, and the worker may delete the outbox rows.
 */
@Singleton
class OtelTelemetryEmitter(
    private val tokenCache: FirebaseIdTokenCache,
    @InternalTelemetryLogging private val loggingPort: LocalLoggingPort,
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
) : TelemetryOtelEmitter {
    private val helpersDelegate = OtelTelemetryEmitterHelpersDelegate()
    private val delegate =
        OtelTelemetryEmitterEmitDelegate(
            loggingPort = loggingPort,
            correlationProvider = correlationProvider,
            helpersDelegate = helpersDelegate,
        )

    override suspend fun emitBatch(events: List<TelemetryEventEntity>): Result<Unit> {
        if (events.isEmpty()) {
            return Result.success(Unit)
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
    private val loggingPort: LocalLoggingPort,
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
                    loggingPort.warning(TAG, "Dropping legacy telemetry event ${entity.eventType}")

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
        loggingPort.warning(
            TAG,
            "Telemetry emit failed with error: $scrubbedError",
        )
        return scrubbedFailureResult(error)
    }
}
