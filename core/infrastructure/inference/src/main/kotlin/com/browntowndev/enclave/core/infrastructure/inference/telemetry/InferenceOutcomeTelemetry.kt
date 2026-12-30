package com.browntowndev.enclave.core.infrastructure.inference.telemetry

import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.support.debuglog.DebugLog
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
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import java.math.BigDecimal
import java.net.URI
import java.util.UUID

internal const val LOCAL_TELEMETRY_PROVIDER = "local"
private const val HTTP_DEFAULT_PORT = 80
private const val HTTPS_DEFAULT_PORT = 443

/**
 * Normalizes a telemetry provider value to host + base path only (ENC-1320).
 * Preserves the fixed `"local"` value; strips userinfo, query strings,
 * fragments, default ports, and trailing slashes so credentials or per-request
 * parameters can never leak into telemetry. Falls back to [fallback] when
 * [rawUrl] is blank or not a valid HTTP(S) URI.
 */
internal fun sanitizeTelemetryProvider(
    rawUrl: String?,
    fallback: String,
): String {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.equals(LOCAL_TELEMETRY_PROVIDER, ignoreCase = true)) {
        return LOCAL_TELEMETRY_PROVIDER
    }
    val uri = runCatching { URI(trimmed) }.getOrNull()
    val scheme = uri?.scheme?.lowercase()
    val host = uri?.host?.lowercase()?.takeIf { it.isNotBlank() }
    val validHttp = uri != null && (scheme == "http" || scheme == "https") && host != null
    return if (!validHttp) {
        fallback
    } else {
        val isDefaultPort =
            (scheme == "http" && uri.port == HTTP_DEFAULT_PORT) ||
                (scheme == "https" && uri.port == HTTPS_DEFAULT_PORT)
        val portPart = if (uri.port != -1 && !isDefaultPort) ":${uri.port}" else ""
        val path = uri.rawPath?.trimEnd('/').orEmpty()
        "$scheme://$host$portPart$path"
    }
}

// ENC-943 (LongParameterList, 12 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal suspend fun Telemetry.emitInferenceExecutionOutcome(
    startedAtMs: Long,
    provider: String,
    modelId: String,
    success: Boolean,
    tokenCount: Int? = null,
    costUsd: BigDecimal? = null,
    inputTokens: Int? = null,
    cacheReadInputTokens: Int? = null,
    baseUrl: String? = null,
    // ENC-843: bounded error taxonomy from the caller's typed failure signal;
    // null fails closed to EXCEPTIONAL / ERROR via InferenceOutcome derivation.
    errorType: OperationErrorType? = null,
    // Optional provider enum/label used for cache-exclusive input detection
    // when [provider] carries a sanitized base URL (ENC-1320).
    providerLabel: String? = null,
) {
    val completedAtMs = System.currentTimeMillis()
    val latencyMs = (completedAtMs - startedAtMs).coerceAtLeast(0)
    val cacheHitRate =
        cacheReadInputTokens?.let { cached ->
            val input = inputTokens ?: 0
            val total =
                if (TelemetryProviderKey.fromLabel(providerLabel ?: provider).reportsCacheExclusiveInput) {
                    // Only Anthropic reports input_tokens excluding cache; add cache read back.
                    input + cached
                } else {
                    input
                }
            if (total > 0) cached.toDouble() / total.toDouble() else 0.0
        }
    suspendRunCatching {
        emit(
            InferenceOutcome(
                eventId = TelemetryEventId(UUID.randomUUID().toString()),
                timestampMs = completedAtMs,
                provider = TelemetryProviderName(provider),
                modelId = TelemetryModelId(modelId),
                latencyMs = latencyMs,
                tokenCount = tokenCount,
                costUsd = costUsd,
                success = success,
                errorType = errorType,
            ),
        )
        emitProviderExecutionMetrics(
            telemetry = this,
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
        DebugLog.w(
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
    telemetry: Telemetry,
    provider: String,
    values: ProviderMetricValues,
    completedAtMs: Long,
    baseUrl: String? = null,
) {
    val latencyMs = values.latencyMs
    val tokenCount = values.tokenCount
    val cacheHitRate = values.cacheHitRate
    telemetry.emit(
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
        telemetry.emit(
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
        telemetry.emit(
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
        telemetry.emit(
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
