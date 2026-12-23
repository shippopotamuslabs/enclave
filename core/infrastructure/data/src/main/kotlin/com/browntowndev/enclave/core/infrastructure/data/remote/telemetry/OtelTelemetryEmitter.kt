package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.TelemetryDecodeResult
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.decode
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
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
        GlobalOpenTelemetry.get().getLogsBridge().loggerBuilder(INSTRUMENTATION_SCOPE_NAME).build()
    },
    private val meterProvider: () -> Meter = {
        GlobalOpenTelemetry.get().getMeter(INSTRUMENTATION_SCOPE_NAME)
    },
) : TelemetryOtelEmitter {
    override suspend fun emitBatch(events: List<TelemetryEventEntity>): Result<Unit> {
        if (events.isEmpty()) {
            return Result.success(Unit)
        }
        return try {
            tokenCache.refresh()
            val logger = loggerProvider()
            val instruments = Instruments()
            events.forEach { entity ->
                try {
                    emitDecodedEntity(entity = entity, logger = logger, instruments = instruments)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    emitFallback(entity, logger, error)
                }
            }
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failureResult(error)
        }
    }

    private class Instruments {
        var histogram: DoubleHistogram? = null
        var operationCounter: LongCounter? = null
    }

    private fun emitDecodedEntity(
        entity: TelemetryEventEntity,
        logger: Logger,
        instruments: Instruments,
    ) {
        when (val decoded = entity.decode()) {
            // ENC-281: legacy exception-record rows (written before
            // the OTLP path was deleted) are consumed and dropped
            // here; the batch still succeeds and the upload
            // adapter deletes the row with the rest of the batch.
            TelemetryDecodeResult.LegacyDrop ->
                loggingPort.warning(TAG, "Dropping legacy telemetry event ${entity.eventType}")

            is TelemetryDecodeResult.Decoded ->
                emitDecodedEvent(
                    entity = entity,
                    decoded = decoded,
                    logger = logger,
                    instruments = instruments,
                )
        }
    }

    private fun emitDecodedEvent(
        entity: TelemetryEventEntity,
        decoded: TelemetryDecodeResult.Decoded,
        logger: Logger,
        instruments: Instruments,
    ) {
        when (val domain = decoded.event) {
            is InferenceOutcome -> emitInferenceOutcome(entity, domain, logger)
            is ToolOutcome -> emitToolOutcome(entity, domain, logger)
            is OperationOutcome ->
                emitOperationOutcome(
                    entity = entity,
                    outcome = domain,
                    logger = logger,
                    counter = instruments.operationCounter(),
                )
            is ProviderMetric -> recordProviderMetric(domain, instruments.histogram())
            else -> emitFallback(entity, logger, IllegalArgumentException("Unsupported telemetry event"))
        }
    }

    private fun Instruments.operationCounter(): LongCounter =
        operationCounter ?: meterProvider()
            .counterBuilder(OPERATION_OUTCOMES_INSTRUMENT)
            .setUnit("1")
            .setDescription("Enclave operation outcomes")
            .build()
            .also { operationCounter = it }

    private fun Instruments.histogram(): DoubleHistogram =
        histogram ?: meterProvider()
            .histogramBuilder(PROVIDER_METRIC_INSTRUMENT)
            .setUnit("1")
            .setDescription("Enclave provider metric observations")
            .build()
            .also { histogram = it }

    private fun emitInferenceOutcome(
        entity: TelemetryEventEntity,
        outcome: InferenceOutcome,
        logger: Logger,
    ) {
        val attributes =
            baseAttributes(entity, correlationProvider.correlationContext()).apply {
                put(AttributeKey.stringKey("provider"), scrub(outcome.provider))
                put(AttributeKey.stringKey("model.id"), scrub(outcome.modelId))
                put(AttributeKey.longKey("latency.ms"), outcome.latencyMs)
                outcome.tokenCount?.let { put(AttributeKey.longKey("token.count"), it.toLong()) }
                outcome.costUsd?.let { put(AttributeKey.doubleKey("cost.usd"), it.toDouble()) }
                put(AttributeKey.booleanKey("success"), outcome.success)
                outcome.errorMessage?.let {
                    put(AttributeKey.stringKey("error.message"), scrub(it))
                }
                if (!outcome.success) {
                    put(
                        AttributeKey.stringKey("enclave.failure.class"),
                        outcomeFailureClassCode(outcome.failureClass),
                    )
                    put(
                        AttributeKey.stringKey("error.type"),
                        (outcome.errorType ?: OperationErrorType.UNKNOWN).code,
                    )
                }
            }
        emitLog(entity, outcome.severity, logger, attributes.build())
    }

    private fun emitToolOutcome(
        entity: TelemetryEventEntity,
        outcome: ToolOutcome,
        logger: Logger,
    ) {
        val attributes =
            baseAttributes(entity, correlationProvider.correlationContext()).apply {
                put(AttributeKey.stringKey("tool.name"), scrub(outcome.toolName))
                outcome.provider?.let { put(AttributeKey.stringKey("provider"), scrub(it)) }
                outcome.modelId?.let { put(AttributeKey.stringKey("model.id"), scrub(it)) }
                put(AttributeKey.longKey("latency.ms"), outcome.latencyMs)
                put(AttributeKey.booleanKey("success"), outcome.success)
                outcome.errorMessage?.let {
                    put(AttributeKey.stringKey("error.message"), scrub(it))
                }
                if (!outcome.success) {
                    put(
                        AttributeKey.stringKey("enclave.failure.class"),
                        outcomeFailureClassCode(outcome.failureClass),
                    )
                    put(
                        AttributeKey.stringKey("error.type"),
                        (outcome.errorType ?: OperationErrorType.UNKNOWN).code,
                    )
                }
            }
        emitLog(entity, outcome.severity, logger, attributes.build())
    }

    /**
     * Dual-signal emission (ENC-840): a structured log record for support
     * drill-down (scrubbed error detail, correlation attributes) plus one
     * low-cardinality counter observation for failure-rate alerting. The
     * counter carries ONLY operation.name / operation.outcome and, on
     * failure, enclave.failure.class / error.type — never error.message,
     * session, correlation or install values. Both signals fire for
     * successes and failures so rates have denominators.
     */
    private fun emitOperationOutcome(
        entity: TelemetryEventEntity,
        outcome: OperationOutcome,
        logger: Logger,
        counter: LongCounter,
    ) {
        val isFailure = outcome.outcome == OperationOutcomeKind.FAILURE
        val failureCode = if (isFailure) failureClassCode(outcome) else null
        val logOperationName = scrub(outcome.operationName)
        // ENC-840: prefer correlation captured at persist time; rows written
        // before capture existed fall back to the live provider context.
        val live = correlationProvider.correlationContext()
        val correlation =
            TelemetryCorrelationContext(
                sessionId = outcome.sessionId?.takeIf { it.isNotBlank() } ?: live.sessionId,
                installIdHash = outcome.installIdHash?.takeIf { it.isNotBlank() } ?: live.installIdHash,
                appVersion = outcome.appVersion?.takeIf { it.isNotBlank() } ?: live.appVersion,
            )
        val attributes =
            baseAttributes(entity, correlation).apply {
                putOperationDimensions(outcome, isFailure, failureCode, logOperationName)
                if (isFailure) {
                    outcome.errorMessage?.let {
                        put(AttributeKey.stringKey("error.message"), scrub(it))
                    }
                }
                outcome.latencyMs?.let { put(AttributeKey.longKey("latency.ms"), it) }
                outcome.retryAttempt?.let {
                    put(AttributeKey.longKey("retry.attempt"), it.toLong())
                }
                outcome.isTerminal?.let { put(AttributeKey.booleanKey("is.terminal"), it) }
                outcome.correlationId?.let {
                    put(AttributeKey.stringKey(TelemetryCorrelationAttributes.CORRELATION_ID), scrub(it))
                }
            }
        emitLog(entity, outcome.severity, logger, attributes.build())
        // The counter is exactly the shared dimensions with a bounded
        // operation.name, so a non-conforming caller value cannot explode
        // metric cardinality; the scrubbed original stays on the log.
        val counterAttributes =
            Attributes
                .builder()
                .apply {
                    putOperationDimensions(outcome, isFailure, failureCode, boundedOperationName(logOperationName))
                }.build()
        counter.add(1L, counterAttributes)
    }

    /**
     * The dimensions shared by the operation log record and its counter:
     * the counter is this subset minus the log-only high-cardinality
     * fields (error.message, latency, correlation), kept single-sourced
     * here so the two signals cannot drift (ENC-840).
     */
    private fun AttributesBuilder.putOperationDimensions(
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

    private fun boundedOperationName(scrubbedName: String): String =
        if (OPERATION_NAME_PATTERN.matches(scrubbedName)) scrubbedName else UNKNOWN_OPERATION_NAME

    private fun failureClassCode(outcome: OperationOutcome): String =
        when (outcome.effectiveFailureClass) {
            FailureClassification.EXPECTED -> "expected"
            else -> "exceptional"
        }

    /**
     * Inference/tool failures are expected outcome values (ENC-843): a
     * missing classification defaults to expected, never exceptional.
     */
    private fun outcomeFailureClassCode(failureClass: FailureClassification?): String =
        when (failureClass) {
            FailureClassification.EXCEPTIONAL -> "exceptional"
            else -> "expected"
        }

    private fun recordProviderMetric(
        metric: ProviderMetric,
        histogram: DoubleHistogram,
    ) {
        val attributes =
            Attributes
                .builder()
                .put(AttributeKey.stringKey("provider"), scrub(metric.provider))
                .put(AttributeKey.stringKey("metric.name"), scrub(metric.metricName))
                .apply {
                    metric.baseUrl?.let { put(AttributeKey.stringKey("base.url"), scrub(it)) }
                }.build()
        histogram.record(metric.metricValue, attributes)
    }

    private fun emitFallback(
        entity: TelemetryEventEntity,
        logger: Logger,
        error: Exception,
    ) {
        val attributes =
            baseAttributes(entity, correlationProvider.correlationContext()).apply {
                put(AttributeKey.stringKey("enclave.emit.error"), scrub(error.message))
            }
        emitLog(entity, recordedSeverity(entity), logger, attributes.build())
    }

    private fun recordedSeverity(entity: TelemetryEventEntity): TelemetrySeverity =
        runCatching { TelemetrySeverity.valueOf(entity.severity.uppercase()) }
            .getOrDefault(TelemetrySeverity.ERROR)

    private fun emitLog(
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

    private fun baseAttributes(
        entity: TelemetryEventEntity,
        correlation: TelemetryCorrelationContext,
    ): AttributesBuilder =
        Attributes
            .builder()
            .put(AttributeKey.stringKey("enclave.event.id"), entity.id)
            .put(AttributeKey.stringKey("enclave.event.type"), entity.eventType)
            .put(AttributeKey.stringKey("enclave.event.payload"), scrub(entity.payloadJson))
            .put(AttributeKey.stringKey(TelemetryCorrelationAttributes.SESSION_ID), scrub(correlation.sessionId))
            .put(
                AttributeKey.stringKey(TelemetryCorrelationAttributes.INSTALL_ID_HASH),
                scrub(correlation.installIdHash),
            ).put(AttributeKey.stringKey(TelemetryCorrelationAttributes.APP_VERSION), scrub(correlation.appVersion))

    @Suppress("MagicNumber")
    private fun severityNumber(severity: TelemetrySeverity): Severity =
        when (severity) {
            TelemetrySeverity.DEBUG -> Severity.DEBUG
            TelemetrySeverity.INFO -> Severity.INFO
            TelemetrySeverity.WARNING -> Severity.WARN
            TelemetrySeverity.ERROR -> Severity.ERROR
        }

    private fun scrub(value: String?): String = TelemetryPiiScrubber.scrub(value).orEmpty()

    private fun failureResult(error: Throwable): Result<Unit> {
        val scrubbedError = TelemetryPiiScrubber.scrub(error.message).orEmpty()
        loggingPort.warning(
            TAG,
            "Telemetry emit failed with error: $scrubbedError",
        )
        return Result.failure(
            IOException(
                scrubbedError.ifBlank { "Telemetry emit failed" },
                TelemetryPiiScrubber.sanitizeThrowable(error),
            ),
        )
    }

    companion object {
        private const val TAG = "OtelTelemetryEmitter"
        const val INSTRUMENTATION_SCOPE_NAME = "com.browntowndev.enclave.telemetry"
        const val PROVIDER_METRIC_INSTRUMENT = "enclave.provider.metric"
        const val OPERATION_OUTCOMES_INSTRUMENT = "enclave.operation.outcomes"

        // Bounded dot-separated segments (e.g. `model.download`); anything
        // else (URLs, paths, user input) collapses to the fallback on the
        // counter so it cannot create unbounded metric series (ENC-840).
        private val OPERATION_NAME_PATTERN = Regex("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*$")
        private const val UNKNOWN_OPERATION_NAME = "unknown"
    }
}
