package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.inference.ModelApiTransportHeuristics
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceErrorClassifier.Failure

private val MODEL_API_UNAVAILABLE =
    Regex("""(?i)model api unavailable:\s*(.+?)(?:\s*\(attempts=\d+\))?$""")

private val GUARDRAIL_RETRY_EXHAUSTED =
    Regex("""(?i)guardrail exceeded:\s*model_api_retries_exhausted:\s*(.+)$""")

internal fun mapPromptTooLarge(normalized: String): Failure? {
    val isPipelineCeiling =
        normalized.contains("tier=pipeline", ignoreCase = true) &&
            normalized.contains("exceeds hard ceiling", ignoreCase = true)
    val isCompactionCeiling =
        normalized.contains("compaction failed", ignoreCase = true) &&
            (
                normalized.contains("exceeds hard ceiling", ignoreCase = true) ||
                    normalized.contains("projected prompt", ignoreCase = true)
            )
    if (!isPipelineCeiling && !isCompactionCeiling) {
        return null
    }
    return Failure(
        category = ChatInferenceErrorCategory.PROMPT_TOO_LARGE,
        kind = ChatInferenceFailureKind.PROMPT_TOO_LARGE,
    )
}

internal fun mapAllowanceExhausted(normalized: String): Failure? {
    if (!normalized.contains("monthly inference allowance exhausted", ignoreCase = true)) {
        return null
    }
    return Failure(
        category = ChatInferenceErrorCategory.GENERIC,
        kind = ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED,
    )
}

internal fun mapGuardrailExceeded(
    normalized: String,
    httpStatusFromRaw: Int?,
    providerDetailFromRaw: String?,
): Failure? {
    if (!normalized.contains("guardrail exceeded", ignoreCase = true)) {
        return null
    }

    return when {
        normalized.contains("model_api_retries_exhausted", ignoreCase = true) ->
            mapRetryExhaustedGuardrail(normalized, httpStatusFromRaw, providerDetailFromRaw)
        normalized.contains("max_tool_turns", ignoreCase = true) ||
            normalized.contains("max_turns", ignoreCase = true) ||
            normalized.contains("max_model_requests_per_turn", ignoreCase = true) ->
            Failure(
                category = ChatInferenceErrorCategory.AGENT_LIMIT,
                kind = ChatInferenceFailureKind.AGENT_LIMIT,
            )
        else -> null
    }
}

internal fun mapRetryExhaustedGuardrail(
    normalized: String,
    httpStatusFromRaw: Int?,
    providerDetailFromRaw: String?,
): Failure {
    val embeddedMessage =
        GUARDRAIL_RETRY_EXHAUSTED
            .find(normalized)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
    if (embeddedMessage != null) {
        val httpStatus = httpStatusFromRaw ?: extractHttpStatus(embeddedMessage)
        val providerDetail =
            providerDetailFromRaw ?: extractProviderDetail(embeddedMessage, httpStatus)
        mapHttpStatus(httpStatus, providerDetail)?.let { return it }
        ChatInferenceErrorSanitizer.sanitizeProviderDetail(embeddedMessage)?.let { sanitized ->
            return if (isRateLimitedDetail(httpStatus, sanitized)) {
                Failure(
                    category = ChatInferenceErrorCategory.RATE_LIMITED,
                    kind = ChatInferenceFailureKind.RATE_LIMITED,
                    providerDetail = sanitized,
                )
            } else {
                Failure(
                    category = ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
                    kind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
                    providerDetail = sanitized,
                )
            }
        }
    }

    return Failure(
        category = ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
        kind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
    )
}

internal fun isRateLimitedDetail(
    httpStatus: Int?,
    sanitized: String,
): Boolean {
    val normalizedDetail = sanitized.lowercase()
    return httpStatus == ModelApiTransportHeuristics.HTTP_TOO_MANY_REQUESTS ||
        normalizedDetail.contains("rate limit") ||
        normalizedDetail.contains("too many requests") ||
        normalizedDetail.contains("limit exhausted") ||
        normalizedDetail.contains("limit will reset")
}

internal fun mapModelApiUnavailable(
    normalized: String,
    httpStatusFromRaw: Int?,
    providerDetailFromRaw: String?,
): Failure? {
    val match = MODEL_API_UNAVAILABLE.find(normalized) ?: return null

    val innerMessage = match.groupValues[1].trim()
    val innerHttpStatus = httpStatusFromRaw ?: extractHttpStatus(innerMessage)
    val providerDetail =
        providerDetailFromRaw ?: extractProviderDetail(innerMessage, innerHttpStatus)
    mapHttpStatus(innerHttpStatus, providerDetail)?.let { return it }

    val transientStreamFailure =
        ModelApiTransportHeuristics.isRecoverableStreamTermination(innerMessage) ||
            ModelApiTransportHeuristics.isTransientTransportMessage(innerMessage.lowercase())

    return if (transientStreamFailure) {
        Failure(
            category = ChatInferenceErrorCategory.TRANSPORT_FAILURE,
            kind = ChatInferenceFailureKind.TRANSPORT_FAILURE,
        )
    } else {
        withProviderDetail(
            category = ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
            kind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            providerDetail = innerMessage,
        )
    }
}

internal fun mapStreamTermination(normalized: String): Failure? {
    if (extractHttpStatus(normalized) != null) {
        return null
    }
    val isStreamFailure =
        normalized.contains("stream ended unexpectedly", ignoreCase = true) ||
            normalized.contains("model stream ended unexpectedly", ignoreCase = true) ||
            ModelApiTransportHeuristics.isRecoverableStreamTermination(normalized)
    if (!isStreamFailure) {
        return null
    }
    return Failure(
        category = ChatInferenceErrorCategory.TRANSPORT_FAILURE,
        kind = ChatInferenceFailureKind.TRANSPORT_FAILURE,
    )
}

internal fun mapAgentInternal(normalized: String): Failure? {
    if (!ChatInferenceErrorSanitizer.looksLikeAgentInternalMessage(normalized)) {
        return null
    }
    return Failure(
        category = ChatInferenceErrorCategory.AGENT_INTERNAL,
        kind = ChatInferenceFailureKind.AGENT_INTERNAL,
    )
}

internal fun mapModelStopped(normalized: String): Failure? {
    if (!normalized.contains("model stopped before completion", ignoreCase = true)) {
        return null
    }
    return if (normalized.contains("max_tokens", ignoreCase = true)) {
        Failure(
            category = ChatInferenceErrorCategory.TOKEN_LIMIT,
            kind = ChatInferenceFailureKind.TOKEN_LIMIT,
        )
    } else {
        Failure(
            category = ChatInferenceErrorCategory.GENERIC,
            kind = ChatInferenceFailureKind.MODEL_STOPPED,
        )
    }
}

internal fun mapHttpStatus(
    httpStatus: Int?,
    providerDetail: String?,
): Failure? =
    when (httpStatus) {
        ModelApiTransportHeuristics.HTTP_UNAUTHORIZED ->
            withProviderDetail(
                category = ChatInferenceErrorCategory.AUTH_FAILURE,
                kind = ChatInferenceFailureKind.AUTH_FAILURE,
                providerDetail = providerDetail,
            )
        ModelApiTransportHeuristics.HTTP_FORBIDDEN ->
            withProviderDetail(
                category = ChatInferenceErrorCategory.ACCESS_DENIED,
                kind = ChatInferenceFailureKind.ACCESS_DENIED,
                providerDetail = providerDetail,
            )
        ModelApiTransportHeuristics.HTTP_NOT_FOUND ->
            withProviderDetail(
                category = ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND,
                kind = ChatInferenceFailureKind.ENDPOINT_NOT_FOUND,
                providerDetail = providerDetail,
            )
        ModelApiTransportHeuristics.HTTP_TOO_MANY_REQUESTS ->
            withProviderDetail(
                category = ChatInferenceErrorCategory.RATE_LIMITED,
                kind = ChatInferenceFailureKind.RATE_LIMITED,
                providerDetail = providerDetail,
            )
        ModelApiTransportHeuristics.HTTP_REQUEST_TIMEOUT,
        ModelApiTransportHeuristics.HTTP_BAD_GATEWAY,
        ModelApiTransportHeuristics.HTTP_SERVICE_UNAVAILABLE,
        ModelApiTransportHeuristics.HTTP_GATEWAY_TIMEOUT,
        ->
            withProviderDetail(
                category = ChatInferenceErrorCategory.TRANSPORT_FAILURE,
                kind = ChatInferenceFailureKind.TRANSPORT_FAILURE,
                providerDetail = providerDetail,
            )
        ModelApiTransportHeuristics.HTTP_BAD_REQUEST ->
            withProviderDetail(
                category = ChatInferenceErrorCategory.INVALID_REQUEST,
                kind = ChatInferenceFailureKind.INVALID_REQUEST,
                providerDetail = providerDetail,
            )
        else -> null
    }
