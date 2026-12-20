package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.inference.ModelApiTransportHeuristics

/**
 * Classifies inference and agent-loop failures into a typed kind plus an
 * optional sanitized provider detail (ENC-275). This is the translation owner
 * for failures caught at the generation boundary: it decides *which* failure
 * happened, never how to word it. User-facing copy for each kind lives in
 * presentation (feature/chat).
 *
 * Classification rules are ported verbatim from the former domain
 * `ChatInferenceUserErrorMapper`; only the copy production moved out.
 */
object ChatInferenceErrorClassifier {
    /** Typed classification of one failure. [providerDetail] is sanitized provider text, or null. */
    data class Failure(
        val category: ChatInferenceErrorCategory,
        val kind: ChatInferenceFailureKind,
        val providerDetail: String? = null,
    )

    private const val MAX_CAUSE_CHAIN_DEPTH = 32

    private val PREFIX_PATTERNS =
        listOf(
            Regex("""(?i)^sorry, something went wrong\. please try again\.\s*"""),
            Regex("""(?i)^error:\s*"""),
            Regex("""(?i)^agent loop failed:\s*"""),
            Regex("""(?i)^completeSingleTurn failed:\s*"""),
            Regex("""(?i)^model turn failed \((?:transient|permanent)\):\s*"""),
        )
    private val MODEL_API_UNAVAILABLE =
        Regex("""(?i)model api unavailable:\s*(.+?)(?:\s*\(attempts=\d+\))?$""")
    private val GUARDRAIL_RETRY_EXHAUSTED =
        Regex("""(?i)guardrail exceeded:\s*model_api_retries_exhausted:\s*(.+)$""")
    // Pattern order is this classifier's own (ENC-791): status= first, then
    // the shared HTTP and bare-prefix patterns, then code[=:] with a word
    // boundary. ModelTurnFailureClassifier orders its list differently.
    private val HTTP_STATUS_PATTERNS =
        listOf(
            Regex("""(?i)\bstatus=(\d{3})\b"""),
            ModelApiTransportHeuristics.HTTP_STATUS_WORD_REGEX,
            Regex("""(?i)\bcode[=:]\s*(\d{3})\b"""),
            ModelApiTransportHeuristics.BARE_STATUS_PREFIX_REGEX,
        )
    private val BODY_MESSAGE = Regex("""(?i)message=([^,}]+)""")

    fun classify(error: Throwable): Failure =
        when (error) {
            is InferenceBusyException ->
                Failure(
                    category = ChatInferenceErrorCategory.BUSY,
                    kind = ChatInferenceFailureKind.BUSY,
                    providerDetail =
                        ChatInferenceErrorSanitizer.sanitizeTitleCandidate(error.message),
                )
            is ActiveModelConfigurationDecryptException ->
                Failure(
                    category = ChatInferenceErrorCategory.DECRYPT_FAILURE,
                    kind = ChatInferenceFailureKind.DECRYPT_FAILURE,
                )
            else -> classifyMessage(collectMessages(error))
        }

    fun classifyMessage(rawMessage: String?): Failure {
        val httpStatusFromRaw = rawMessage?.let(::extractHttpStatus)
        val providerDetailFromRaw =
            rawMessage?.let { raw ->
                extractProviderDetail(raw, httpStatusFromRaw ?: extractHttpStatus(raw))
            }
        val normalized = normalizeMessage(rawMessage)
        if (normalized.isBlank()) {
            return genericFailure()
        }

        val specialized =
            sequenceOf(
                mapPromptTooLarge(normalized),
                mapGuardrailExceeded(normalized, httpStatusFromRaw, providerDetailFromRaw),
                mapModelApiUnavailable(normalized, httpStatusFromRaw, providerDetailFromRaw),
                mapModelStopped(normalized),
                mapStreamTermination(normalized),
                mapAgentInternal(normalized),
            ).firstNotNullOfOrNull { it }

        if (specialized != null) {
            return specialized
        }

        val httpStatus = httpStatusFromRaw ?: extractHttpStatus(normalized)
        val providerDetail =
            providerDetailFromRaw ?: extractProviderDetail(normalized, httpStatus)
        return mapHttpStatus(httpStatus, providerDetail)
            ?: providerDetail?.let { detail ->
                Failure(
                    category = ChatInferenceErrorCategory.GENERIC,
                    kind = ChatInferenceFailureKind.GENERIC,
                    providerDetail =
                        ChatInferenceErrorSanitizer.sanitizeProviderDetail(detail),
                )
            }
            ?: genericFailure()
    }

    private fun genericFailure(): Failure =
        Failure(
            category = ChatInferenceErrorCategory.GENERIC,
            kind = ChatInferenceFailureKind.GENERIC,
        )

    private fun withProviderDetail(
        category: ChatInferenceErrorCategory,
        kind: ChatInferenceFailureKind,
        providerDetail: String?,
    ): Failure =
        Failure(
            category = category,
            kind = kind,
            providerDetail =
                providerDetail?.let(ChatInferenceErrorSanitizer::sanitizeProviderDetail),
        )

    private fun collectMessages(error: Throwable): String {
        val seen = mutableSetOf<Throwable>(error)
        val messages =
            generateSequence(error) { current ->
                current.cause?.takeIf { it !== current && seen.add(it) }
            }.take(MAX_CAUSE_CHAIN_DEPTH)
                .mapNotNull { throwable ->
                    throwable.message?.trim()?.takeIf { it.isNotBlank() }
                }.toList()

        return messages.maxByOrNull { scoreMessage(it) } ?: error.message.orEmpty()
    }

    private fun scoreMessage(message: String): Int {
        val normalized = normalizeMessage(message)
        var score = normalized.length
        if (normalized.contains("limit", ignoreCase = true)) score += 50
        if (normalized.contains("reset at", ignoreCase = true)) score += 50
        if (ChatInferenceErrorSanitizer.looksLikeStackTrace(normalized)) score -= 1_000
        if (normalized.startsWith("exception=", ignoreCase = true)) score -= 100
        return score
    }

    private fun normalizeMessage(rawMessage: String?): String {
        if (rawMessage.isNullOrBlank()) return ""

        val withoutStackTrace =
            rawMessage
                .lineSequence()
                .takeWhile { line ->
                    !ChatInferenceSdkMetadata.STACK_TRACE_LINE.containsMatchIn(line) &&
                        !line.contains("Caused by:")
                }.joinToString("\n")
                .trim()

        var message = withoutStackTrace
        PREFIX_PATTERNS.forEach { pattern ->
            message = message.replace(pattern, "").trim()
        }

        return message
            .replace(ChatInferenceSdkMetadata.EXCEPTION_MESSAGE_PREFIX, "")
            .replace(ChatInferenceSdkMetadata.STATUS_SUFFIX_INLINE, "")
            .trim()
    }

    private fun mapPromptTooLarge(normalized: String): Failure? {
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

    private fun mapGuardrailExceeded(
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

    private fun mapRetryExhaustedGuardrail(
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

    private fun isRateLimitedDetail(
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

    private fun mapModelApiUnavailable(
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

    private fun mapStreamTermination(normalized: String): Failure? {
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

    private fun mapAgentInternal(normalized: String): Failure? {
        if (!ChatInferenceErrorSanitizer.looksLikeAgentInternalMessage(normalized)) {
            return null
        }
        return Failure(
            category = ChatInferenceErrorCategory.AGENT_INTERNAL,
            kind = ChatInferenceFailureKind.AGENT_INTERNAL,
        )
    }

    private fun mapModelStopped(normalized: String): Failure? {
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

    private fun mapHttpStatus(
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

    private fun extractHttpStatus(message: String): Int? =
        ModelApiTransportHeuristics.extractHttpStatus(message, HTTP_STATUS_PATTERNS)

    private fun extractProviderDetail(
        message: String,
        httpStatus: Int?,
    ): String? {
        val bodyMessage =
            BODY_MESSAGE
                .findAll(message)
                .map { it.groupValues[1].trim() }
                .lastOrNull()
        if (bodyMessage != null) {
            val sanitized = ChatInferenceErrorSanitizer.sanitizeProviderDetail(bodyMessage)
            if (sanitized != null) return sanitized
        }

        if (httpStatus == null) {
            return ChatInferenceErrorSanitizer.sanitizeProviderDetail(message)
        }

        val afterStatus =
            Regex("""(?i)\b$httpStatus:\s*(.+)$""")
                .find(message)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
        return ChatInferenceErrorSanitizer.sanitizeProviderDetail(afterStatus)
            ?: ChatInferenceErrorSanitizer.sanitizeProviderDetail(message)
    }
}
