package com.browntowndev.enclave.core.infrastructure.inference.telemetry

import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetryBaseUrl
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryMetricName
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderKey
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderName
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import java.math.BigDecimal
import java.util.UUID

// ENC-943 (LongParameterList, 13 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal suspend fun TelemetryEventPort?.emitInferenceExecutionOutcome(
    startedAtMs: Long,
    provider: String,
    modelId: String,
    success: Boolean,
    tokenCount: Int? = null,
    costUsd: BigDecimal? = null,
    inputTokens: Int? = null,
    cacheReadInputTokens: Int? = null,
    baseUrl: String? = null,
    // ENC-312: severity is a property of the classified outcome value, set at
    // the emit source. Expected provider failures are WARNING; only an
    // unclassified/unexpected failure (generic catch at the call site) is ERROR.
    severity: TelemetrySeverity = if (success) TelemetrySeverity.INFO else TelemetrySeverity.WARNING,
    // ENC-843: bounded error taxonomy from the caller's typed failure signal;
    // null leaves the emitter default (unknown).
    errorType: OperationErrorType? = null,
    // ENC-315: emit failures are surfaced once at this boundary via the caller's
    // logging port instead of being swallowed (canon section 10/E4).
    loggingPort: LoggingPort? = null,
) {
    val port = this ?: return
    val completedAtMs = System.currentTimeMillis()
    val latencyMs = (completedAtMs - startedAtMs).coerceAtLeast(0)
    val cacheHitRate =
        cacheReadInputTokens?.let { cached ->
            val input = inputTokens ?: 0
            val total =
                if (TelemetryProviderKey.fromLabel(provider).reportsCacheExclusiveInput) {
                    // Only Anthropic reports input_tokens excluding cache; add cache read back.
                    input + cached
                } else {
                    input
                }
            if (total > 0) cached.toDouble() / total.toDouble() else 0.0
        }
    suspendRunCatching {
        port.emitInferenceOutcome(
            InferenceOutcome(
                eventId = TelemetryEventId(UUID.randomUUID().toString()),
                timestampMs = completedAtMs,
                provider = TelemetryProviderName(provider),
                modelId = TelemetryModelId(modelId),
                latencyMs = latencyMs,
                tokenCount = tokenCount,
                costUsd = costUsd,
                success = success,
                severity = severity,
                errorType = errorType,
            ),
        )
        emitProviderExecutionMetrics(
            port = port,
            provider = provider,
            values =
                ProviderMetricValues(
                    latencyMs = latencyMs,
                    tokenCount = tokenCount,
                    cacheHitRate = cacheHitRate,
                ),
            completedAtMs = completedAtMs,
            baseUrl = baseUrl,
        )
    }.onFailure { error ->
        loggingPort?.warning(
            TAG,
            "Failed to emit inference outcome telemetry: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
        )
    }
}

private const val TAG = "InferenceOutcomeTelemetry"

private data class ProviderMetricValues(
    val latencyMs: Long,
    val tokenCount: Int?,
    val cacheHitRate: Double?,
)

private suspend fun emitProviderExecutionMetrics(
    port: TelemetryEventPort,
    provider: String,
    values: ProviderMetricValues,
    completedAtMs: Long,
    baseUrl: String? = null,
) {
    val latencyMs = values.latencyMs
    val tokenCount = values.tokenCount
    val cacheHitRate = values.cacheHitRate
    port.emitProviderMetric(
        ProviderMetric(
            eventId = TelemetryEventId(UUID.randomUUID().toString()),
            timestampMs = completedAtMs,
            provider = TelemetryProviderName(provider),
            metricName = TelemetryMetricName("latency_ms"),
            metricValue = latencyMs.toDouble(),
            severity = TelemetrySeverity.INFO,
        ),
    )
    tokenCount?.let { tokens ->
        port.emitProviderMetric(
            ProviderMetric(
                eventId = TelemetryEventId(UUID.randomUUID().toString()),
                timestampMs = completedAtMs,
                provider = TelemetryProviderName(provider),
                metricName = TelemetryMetricName("output_tokens"),
                metricValue = tokens.toDouble(),
                severity = TelemetrySeverity.INFO,
            ),
        )
        val tokensPerSec =
            if (latencyMs > 0) {
                tokens.toDouble() / (latencyMs.toDouble() / 1000.0)
            } else {
                0.0
            }
        port.emitProviderMetric(
            ProviderMetric(
                eventId = TelemetryEventId(UUID.randomUUID().toString()),
                timestampMs = completedAtMs,
                provider = TelemetryProviderName(provider),
                metricName = TelemetryMetricName("tokens_per_second"),
                metricValue = tokensPerSec,
                severity = TelemetrySeverity.INFO,
            ),
        )
    }
    cacheHitRate?.let { rate ->
        port.emitProviderMetric(
            ProviderMetric(
                eventId = TelemetryEventId(UUID.randomUUID().toString()),
                timestampMs = completedAtMs,
                provider = TelemetryProviderName(provider),
                metricName = TelemetryMetricName("cache_hit_rate"),
                metricValue = rate,
                severity = TelemetrySeverity.INFO,
                baseUrl =
                    baseUrl
                        ?.takeIf { it.isNotBlank() && !provider.equals("Llama", ignoreCase = true) }
                        ?.let(::TelemetryBaseUrl),
            ),
        )
    }
}
