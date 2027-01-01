package com.browntowndev.enclave.domain.model.telemetry

import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import com.browntowndev.enclave.domain.model.error.HttpStatusCodes
import java.io.IOException
import java.math.BigDecimal
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Closed root contract for all operational telemetry events (ENC-1283).
 * Subtypes carry only strictly typed fields (no raw `String`, `CharSequence`,
 * `Throwable`, or `Any` properties).
 */
sealed interface TelemetryEvent {
    val eventId: TelemetryEventId
    val timestampMs: Long
    val severity: TelemetrySeverity
}

private fun deriveEffectiveFailureClass(
    isFailure: Boolean,
    errorType: OperationErrorType?,
): FailureClassification? =
    if (isFailure) {
        errorType?.failureClass ?: FailureClassification.EXCEPTIONAL
    } else {
        null
    }

private fun deriveOutcomeSeverity(
    isSuccess: Boolean,
    effectiveFailureClass: FailureClassification?,
): TelemetrySeverity =
    when {
        isSuccess -> TelemetrySeverity.INFO
        effectiveFailureClass == FailureClassification.EXPECTED -> TelemetrySeverity.WARNING
        else -> TelemetrySeverity.ERROR
    }

data class InferenceOutcome(
    override val eventId: TelemetryEventId,
    override val timestampMs: Long,
    val provider: TelemetryProviderName,
    val modelId: TelemetryModelId,
    val latencyMs: Long,
    val tokenCount: Int?,
    val costUsd: BigDecimal?,
    val success: Boolean,
    val errorType: OperationErrorType? = null,
) : TelemetryEvent {
    /**
     * Derived classification: null on success; on failure owned by [errorType],
     * defaulting a missing reason to [FailureClassification.EXCEPTIONAL] (fail-closed).
     */
    val effectiveFailureClass: FailureClassification?
        get() = deriveEffectiveFailureClass(isFailure = !success, errorType = errorType)

    /** Derived log severity: INFO success / WARN expected / ERROR exceptional. */
    override val severity: TelemetrySeverity
        get() = deriveOutcomeSeverity(isSuccess = success, effectiveFailureClass = effectiveFailureClass)
}

data class ToolOutcome(
    override val eventId: TelemetryEventId,
    override val timestampMs: Long,
    val toolName: TelemetryToolName,
    val latencyMs: Long,
    val success: Boolean,
    val provider: TelemetryProviderName? = null,
    val modelId: TelemetryModelId? = null,
    val errorType: OperationErrorType? = null,
) : TelemetryEvent {
    /**
     * Derived classification: null on success; on failure owned by [errorType],
     * defaulting a missing reason to [FailureClassification.EXCEPTIONAL] (fail-closed).
     */
    val effectiveFailureClass: FailureClassification?
        get() = deriveEffectiveFailureClass(isFailure = !success, errorType = errorType)

    /** Derived log severity: INFO success / WARN expected / ERROR exceptional. */
    override val severity: TelemetrySeverity
        get() = deriveOutcomeSeverity(isSuccess = success, effectiveFailureClass = effectiveFailureClass)
}

data class ProviderMetric(
    override val eventId: TelemetryEventId,
    override val timestampMs: Long,
    val provider: TelemetryProviderName,
    val metricName: TelemetryMetricName,
    val metricValue: Double,
    override val severity: TelemetrySeverity,
    val baseUrl: TelemetryBaseUrl? = null,
) : TelemetryEvent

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
 * Bounded low-cardinality error taxonomy for telemetry outcomes (OTel
 * semantic-convention style `error.type` codes). Each entry owns its
 * [failureClass] by construction (ENC-1283); unknown wire codes decode
 * as [UNKNOWN], which fails closed to [FailureClassification.EXCEPTIONAL].
 */
enum class OperationErrorType(
    val code: String,
    val failureClass: FailureClassification,
) {
    NETWORK_TIMEOUT("network_timeout", FailureClassification.EXPECTED),
    NETWORK_OFFLINE("network_offline", FailureClassification.EXPECTED),
    HTTP_4XX("http_4xx", FailureClassification.EXPECTED),
    HTTP_5XX("http_5xx", FailureClassification.EXPECTED),
    RATE_LIMITED("rate_limited", FailureClassification.EXPECTED),
    SHA256_MISMATCH("sha256_mismatch", FailureClassification.EXPECTED),
    INSUFFICIENT_STORAGE("insufficient_storage", FailureClassification.EXPECTED),
    AUTH_UNAUTHENTICATED("auth_unauthenticated", FailureClassification.EXPECTED),
    AUTH_NOT_ENTITLED("auth_not_entitled", FailureClassification.EXPECTED),
    VALIDATION_FAILED("validation_failed", FailureClassification.EXPECTED),
    RESOURCE_NOT_FOUND("resource_not_found", FailureClassification.EXPECTED),
    MODEL_NOT_READY("model_not_ready", FailureClassification.EXPECTED),
    CANCELED_BY_POLICY("canceled_by_policy", FailureClassification.EXPECTED),
    BYOK_VAULT_PROVIDER_UNSUPPORTED("byok_vault_provider_unsupported", FailureClassification.EXPECTED),
    TRANSIENT_RETRY("transient_retry", FailureClassification.EXPECTED),
    CLOUD_STEER_CLEAR_MISSED("cloud_steer_clear_missed", FailureClassification.EXPECTED),
    CLOUD_STEER_SUBMIT_REJECTED_BLANK("cloud_steer_submit_rejected_blank", FailureClassification.EXPECTED),
    CLOUD_STEER_SUBMIT_REJECTED_NOT_ACCEPTING("cloud_steer_submit_rejected_not_accepting", FailureClassification.EXPECTED),
    CLOUD_STEER_SUBMIT_REJECTED_ALREADY_PENDING("cloud_steer_submit_rejected_already_pending", FailureClassification.EXPECTED),
    CLOUD_STEER_SUBMIT_REJECTED_ALREADY_CONSUMED("cloud_steer_submit_rejected_already_consumed", FailureClassification.EXPECTED),
    CLOUD_STEER_FOLD_COPY_COUNT_MISMATCH("cloud_steer_fold_copy_count_mismatch", FailureClassification.EXPECTED),
    CLOUD_STEER_NO_TURN_KEY("cloud_steer_no_turn_key", FailureClassification.EXPECTED),
    CLOUD_STEER_NO_FEED("cloud_steer_no_feed", FailureClassification.EXPECTED),
    CLOUD_STEER_CONSUME_RETURNED_FALSE("cloud_steer_consume_returned_false", FailureClassification.EXPECTED),
    CLOUD_STEER_ROLLBACK_RETURNED_FALSE("cloud_steer_rollback_returned_false", FailureClassification.EXPECTED),
    UNEXPECTED_FAILURE("unexpected_failure", FailureClassification.EXCEPTIONAL),
    UNKNOWN("unknown", FailureClassification.EXCEPTIONAL),
    ;

    companion object {
        fun fromCode(code: String): OperationErrorType = entries.firstOrNull { it.code == code } ?: UNKNOWN

        /**
         * Maps a raw HTTP status onto the bounded taxonomy at the transport
         * boundary, so raw codes never enter domain/presentation (ENC-1090).
         * Null and non-error statuses decode as [UNKNOWN].
         */
        fun fromHttpStatus(httpStatus: Int?): OperationErrorType =
            when {
                httpStatus == HttpStatusCodes.UNAUTHORIZED -> AUTH_UNAUTHENTICATED
                httpStatus == HttpStatusCodes.TOO_MANY_REQUESTS -> RATE_LIMITED
                httpStatus in HttpStatusCodes.CLIENT_ERROR_MIN..HttpStatusCodes.CLIENT_ERROR_MAX -> HTTP_4XX
                httpStatus in HttpStatusCodes.SERVER_ERROR_MIN..HttpStatusCodes.SERVER_ERROR_MAX -> HTTP_5XX
                else -> UNKNOWN
            }
    }
}

/**
 * Maps a throwable's typed network/storage signal (see
 * [typedSignalOperationErrorType]) onto a span failure reason, falling
 * back to [OperationErrorType.UNKNOWN] so a missing signal fails closed
 * (ENC-1294). Single home for the fallback rule: span marking in
 * `TelemetryImpl`/adopters and worker classification share it.
 */
fun Throwable?.outcomeFailureReason(): OutcomeFailureReason =
    OutcomeFailureReason(typedSignalOperationErrorType(this) ?: OperationErrorType.UNKNOWN)

private const val NO_SPACE_LEFT_MARKER = "No space left"

/**
 * Shared typed network/storage/model signal mapping (ENC-1184, ex ENC-842;
 * embedding model-not-ready added for ENC-1474): walks the causal chain
 * (cycle-safe) and returns the first typed signal — timeout,
 * offline/host/connect/socket, no-space IO, embedding model not ready — or
 * null when no typed signal is present. One home so layer classifiers cannot
 * drift; callers supply their own fallback for the null case.
 */
fun typedSignalOperationErrorType(cause: Throwable?): OperationErrorType? {
    var current = cause
    val seen = mutableSetOf<Throwable>()
    while (current != null && seen.add(current)) {
        val typed =
            when (current) {
                is EmbeddingModelNotReadyException -> OperationErrorType.MODEL_NOT_READY
                is SocketTimeoutException -> OperationErrorType.NETWORK_TIMEOUT
                is UnknownHostException, is ConnectException, is SocketException -> OperationErrorType.NETWORK_OFFLINE
                is IOException ->
                    if (NO_SPACE_LEFT_MARKER in (current.message ?: "")) {
                        OperationErrorType.INSUFFICIENT_STORAGE
                    } else {
                        null
                    }
                else -> null
            }
        if (typed != null) return typed
        current = current.cause
    }
    return null
}

/**
 * A single structured outcome of a bounded business operation (download,
 * sync, session start, ...), emitted at the outer boundary exactly once —
 * successes included, so failure rates have denominators (ENC-840).
 *
 * [errorType] is null on success and owns failure classification by
 * construction (ENC-1283). Free-form error messages are intentionally absent
 * from the domain telemetry contract so exception text cannot leak onto
 * persisted or exported telemetry.
 * [operationName] is a bounded dot-separated identifier (e.g. `model.download`);
 * it must never carry user input, URLs or paths.
 * [correlationId] is a short support reference (see `CorrelationIdGenerator`)
 * stamped on the log record when present.
 */
data class OperationOutcome(
    override val eventId: TelemetryEventId,
    override val timestampMs: Long,
    val operationName: OperationName,
    val outcome: OperationOutcomeKind,
    val errorType: OperationErrorType? = null,
    val latencyMs: Long? = null,
    val retryAttempt: Int? = null,
    val isTerminal: Boolean? = null,
    val correlationId: CorrelationId? = null,
    // Correlation values captured at persist time (ENC-840); null on rows
    // written before capture existed, where the emitter falls back to the
    // live provider context. Log-only: never metric attributes.
    val sessionId: TelemetrySessionId? = null,
    val installIdHash: TelemetryInstallIdHash? = null,
    val appVersion: TelemetryAppVersion? = null,
    // Exception identity for EXCEPTIONAL failures only (ENC-1322); scrubbed
    // and bounded at emit/codec. Expected failures and successes keep null.
    val exceptionClass: TelemetryExceptionClass? = null,
    val exceptionMessage: TelemetryExceptionMessage? = null,
) : TelemetryEvent {
    /**
     * The failure's classification: null on success; on failure derived from
     * [errorType], defaulting a missing reason to [FailureClassification.EXCEPTIONAL]
     * so a caller bug surfaces as an alert-eligible error, never a pass.
     */
    val effectiveFailureClass: FailureClassification?
        get() = deriveEffectiveFailureClass(isFailure = outcome == OperationOutcomeKind.FAILURE, errorType = errorType)

    /** Derived log severity (ratified ENC-839): INFO success / WARN expected / ERROR exceptional. */
    override val severity: TelemetrySeverity
        get() =
            deriveOutcomeSeverity(
                isSuccess = outcome == OperationOutcomeKind.SUCCESS,
                effectiveFailureClass = effectiveFailureClass,
            )
}
