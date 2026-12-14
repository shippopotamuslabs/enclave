package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toDomain
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProvider
import com.browntowndev.enclave.domain.model.telemetry.ExceptionRecord
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.core.logging.LoggingPort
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
 * Inference/tool/exception outcomes become log records with structured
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
    @InternalTelemetryLogging private val loggingPort: LoggingPort,
    private val correlationProvider: TelemetryCorrelationProvider,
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
            var histogram: DoubleHistogram? = null
            var operationCounter: LongCounter? = null
            events.forEach { entity ->
                try {
                    when (val domain = entity.toDomain()) {
                        is InferenceOutcome -> emitInferenceOutcome(entity, domain, logger)
                        is ToolOutcome -> emitToolOutcome(entity, domain, logger)
                        is OperationOutcome -> {
                            val counter =
                                operationCounter ?: meterProvider()
                                    .counterBuilder(OPERATION_OUTCOMES_INSTRUMENT)
                                    .setUnit("1")
                                    .setDescription("Enclave operation outcomes")
                                    .build()
                                    .also { operationCounter = it }
                            emitOperationOutcome(entity, domain, logger, counter)
                        }
                        is ExceptionRecord -> emitExceptionRecord(entity, domain, logger)
                        is ProviderMetric -> {
                            val metricHistogram =
                                histogram ?: meterProvider()
                                    .histogramBuilder(PROVIDER_METRIC_INSTRUMENT)
                                    .setUnit("1")
                                    .setDescription("Enclave provider metric observations")
                                    .build()
                                    .also { histogram = it }
                            recordProviderMetric(domain, metricHistogram)
                        }
                        else -> emitFallback(entity, logger, IllegalArgumentException("Unsupported telemetry event"))
                    }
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

    private fun emitInferenceOutcome(
        entity: TelemetryEventEntity,
        outcome: InferenceOutcome,
        logger: Logger,
    ) {
        val attributes =
            baseAttributes(entity).apply {
                put(AttributeKey.stringKey("provider"), scrub(outcome.provider))
                put(AttributeKey.stringKey("model.id"), scrub(outcome.modelId))
                put(AttributeKey.longKey("latency.ms"), outcome.latencyMs)
                outcome.tokenCount?.let { put(AttributeKey.longKey("token.count"), it.toLong()) }
                outcome.costUsd?.let { put(AttributeKey.doubleKey("cost.usd"), it.toDouble()) }
                put(AttributeKey.booleanKey("success"), outcome.success)
                outcome.errorMessage?.let {
                    put(AttributeKey.stringKey("error.message"), scrub(it))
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
            baseAttributes(entity).apply {
                put(AttributeKey.stringKey("tool.name"), scrub(outcome.toolName))
                outcome.provider?.let { put(AttributeKey.stringKey("provider"), scrub(it)) }
                outcome.modelId?.let { put(AttributeKey.stringKey("model.id"), scrub(it)) }
                put(AttributeKey.longKey("latency.ms"), outcome.latencyMs)
                put(AttributeKey.booleanKey("success"), outcome.success)
                outcome.errorMessage?.let {
                    put(AttributeKey.stringKey("error.message"), scrub(it))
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
        // Persisted correlation wins: a buffered outcome keeps the producing
        // launch's session/install even when uploaded by a later launch. The
        // live provider context is only the fallback for legacy rows without
        // captured values (and the source of app.version).
        val correlation = correlationProvider.correlationContext()
        val sessionId = outcome.sessionId ?: correlation.sessionId
        val installIdHash = outcome.installIdHash ?: correlation.installIdHash
        val attributes =
            baseAttributes(entity).apply {
                putOperationDimensions(outcome, isFailure, scrub(outcome.operationName))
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
                put(AttributeKey.stringKey(TelemetryCorrelationAttributes.SESSION_ID), scrub(sessionId))
                put(
                    AttributeKey.stringKey(TelemetryCorrelationAttributes.INSTALL_ID_HASH),
                    scrub(installIdHash),
                )
                put(
                    AttributeKey.stringKey(TelemetryCorrelationAttributes.APP_VERSION),
                    scrub(correlation.appVersion),
                )
                outcome.correlationId?.let {
                    put(AttributeKey.stringKey("correlation.id"), scrub(it))
                }
            }
        emitLog(entity, outcome.severity, logger, attributes.build())

        // The counter is exactly the shared dimension subset (log minus the
        // high-cardinality fields), except operation.name is bounded to a
        // validated identifier so a dynamic caller value cannot explode
        // metric cardinality; the log keeps the scrubbed original.
        val counterAttributes =
            Attributes
                .builder()
                .apply {
                    putOperationDimensions(outcome, isFailure, boundedOperationName(outcome.operationName))
                }.build()
        counter.add(1L, counterAttributes)
    }

    /**
     * The four dimensions shared by the log record and the outcome counter
     * (ENC-840). Single-sourcing them keeps the counter visibly equal to the
     * log's dimension subset; callers pass the operation-name value each
     * signal carries (scrubbed original for the log, bounded for the counter).
     */
    private fun AttributesBuilder.putOperationDimensions(
        outcome: OperationOutcome,
        isFailure: Boolean,
        operationName: String,
    ) {
        put(AttributeKey.stringKey("operation.name"), operationName)
        put(AttributeKey.stringKey("operation.outcome"), outcome.outcome.code)
        if (isFailure) {
            put(
                AttributeKey.stringKey("enclave.failure.class"),
                failureClassCode(outcome),
            )
            outcome.errorType?.let {
                put(AttributeKey.stringKey("error.type"), it.code)
            }
        }
    }

    /**
     * Bounds [operationName] for metric attributes: only lowercase
     * dot-separated identifier segments up to a fixed length pass through;
     * anything else (URLs, paths, model ids, user-influenced values) maps to
     * [UNKNOWN_OPERATION_NAME] so each bad value cannot mint a new series.
     */
    private fun boundedOperationName(operationName: String): String =
        if (operationName.length <= MAX_OPERATION_NAME_LENGTH && OPERATION_NAME_PATTERN.matches(operationName)) {
            operationName
        } else {
            UNKNOWN_OPERATION_NAME
        }

    private fun failureClassCode(outcome: OperationOutcome): String =
        when (outcome.effectiveFailureClass) {
            FailureClassification.EXPECTED -> "expected"
            else -> "exceptional"
        }

    private fun emitExceptionRecord(
        entity: TelemetryEventEntity,
        record: ExceptionRecord,
        logger: Logger,
    ) {
        val attributes =
            baseAttributes(entity).apply {
                put(AttributeKey.stringKey("exception.tag"), scrub(record.tag))
                put(AttributeKey.stringKey("exception.message"), scrub(record.message))
                put(AttributeKey.stringKey("exception.type"), scrub(record.throwableType))
                put(AttributeKey.stringKey("exception.stacktrace"), scrub(record.stackTrace))
            }
        emitLog(entity, record.severity, logger, attributes.build())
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
            baseAttributes(entity).apply {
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

    private fun baseAttributes(entity: TelemetryEventEntity): AttributesBuilder =
        Attributes
            .builder()
            .put(AttributeKey.stringKey("enclave.event.id"), entity.id)
            .put(AttributeKey.stringKey("enclave.event.type"), entity.eventType)
            .put(AttributeKey.stringKey("enclave.event.payload"), scrub(entity.payloadJson))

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
        const val UNKNOWN_OPERATION_NAME = "unknown"
        const val MAX_OPERATION_NAME_LENGTH = 64
        val OPERATION_NAME_PATTERN = Regex("""[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)*""")
    }
}
