package com.browntowndev.enclave.domain.model.telemetry

import java.math.BigDecimal

data class InferenceOutcome(
    val eventId: String,
    val timestampMs: Long,
    val provider: String,
    val modelId: String,
    val latencyMs: Long,
    val tokenCount: Int?,
    val costUsd: BigDecimal?,
    val success: Boolean,
    val errorMessage: String?,
    val severity: TelemetrySeverity,
)

data class ToolOutcome(
    val eventId: String,
    val timestampMs: Long,
    val toolName: String,
    val latencyMs: Long,
    val success: Boolean,
    val errorMessage: String?,
    val severity: TelemetrySeverity,
    val provider: String? = null,
    val modelId: String? = null,
)

data class ExceptionRecord(
    val eventId: String,
    val timestampMs: Long,
    val tag: String,
    val message: String,
    val throwableType: String,
    val stackTrace: String,
    val severity: TelemetrySeverity,
    val classification: FailureClassification = FailureClassification.EXCEPTIONAL,
)

data class ProviderMetric(
    val eventId: String,
    val timestampMs: Long,
    val provider: String,
    val metricName: String,
    val metricValue: Double,
    val severity: TelemetrySeverity,
    val baseUrl: String? = null,
)

enum class OperationOutcomeKind(
    val code: String,
) {
    SUCCESS("success"),
    FAILURE("failure"),
    ;

    companion object {
        /** Unknown codes decode as [FAILURE]: never silently claim a success we cannot prove. */
        fun fromCode(code: String): OperationOutcomeKind = entries.firstOrNull { it.code == code } ?: FAILURE
    }
}

/**
 * Bounded low-cardinality error taxonomy for [OperationOutcome] (OTel
 * semantic-convention style `error.type` codes). Unknown wire codes decode
 * as [UNKNOWN] so the taxonomy stays bounded as it grows.
 */
enum class OperationErrorType(
    val code: String,
) {
    NETWORK_TIMEOUT("network_timeout"),
    NETWORK_OFFLINE("network_offline"),
    HTTP_4XX("http_4xx"),
    HTTP_5XX("http_5xx"),
    RATE_LIMITED("rate_limited"),
    SHA256_MISMATCH("sha256_mismatch"),
    INSUFFICIENT_STORAGE("insufficient_storage"),
    AUTH_UNAUTHENTICATED("auth_unauthenticated"),
    AUTH_NOT_ENTITLED("auth_not_entitled"),
    VALIDATION_FAILED("validation_failed"),
    RESOURCE_NOT_FOUND("resource_not_found"),
    CANCELED_BY_POLICY("canceled_by_policy"),
    UNKNOWN("unknown"),
    ;

    companion object {
        fun fromCode(code: String): OperationErrorType = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/**
 * A single structured outcome of a bounded business operation (download,
 * sync, session start, ...), emitted at the outer boundary exactly once —
 * successes included, so failure rates have denominators (ENC-840).
 *
 * [failureClass], [errorType] and [errorMessage] are null on success and
 * carry the failure detail on failure. [operationName] is a bounded
 * dot-separated identifier (e.g. `model.download`); it must never carry
 * user input, URLs or paths. [errorMessage] is scrubbed before persistence
 * and again at emit; it is log-only and never reaches metric attributes.
 * [correlationId] is a short support reference (see `CorrelationIdGenerator`)
 * stamped on the log record when present.
 *
 * [sessionId] and [installIdHash] are captured by the repository at persist
 * time (ENC-840) so a buffered outcome keeps the correlation of the launch
 * that produced it, even when it is uploaded by a later launch. They are
 * null on caller-constructed outcomes and on legacy outbox rows written
 * before capture landed; the emitter then falls back to the live provider
 * context.
 */
data class OperationOutcome(
    val eventId: String,
    val timestampMs: Long,
    val operationName: String,
    val outcome: OperationOutcomeKind,
    val failureClass: FailureClassification? = null,
    val errorType: OperationErrorType? = null,
    val errorMessage: String? = null,
    val latencyMs: Long? = null,
    val retryAttempt: Int? = null,
    val isTerminal: Boolean? = null,
    val correlationId: String? = null,
    val sessionId: String? = null,
    val installIdHash: String? = null,
) {
    /**
     * The failure's classification: null on success; on failure the declared
     * [failureClass], defaulting a missing classification to [EXCEPTIONAL]
     * so a caller bug surfaces as an alert-eligible error, never a pass.
     */
    val effectiveFailureClass: FailureClassification?
        get() =
            if (outcome == OperationOutcomeKind.FAILURE) {
                failureClass ?: FailureClassification.EXCEPTIONAL
            } else {
                null
            }

    /** Derived log severity (ratified ENC-839): INFO success / WARN expected / ERROR exceptional. */
    val severity: TelemetrySeverity
        get() =
            when {
                outcome == OperationOutcomeKind.SUCCESS -> TelemetrySeverity.INFO
                effectiveFailureClass == FailureClassification.EXPECTED -> TelemetrySeverity.WARNING
                else -> TelemetrySeverity.ERROR
            }
}
