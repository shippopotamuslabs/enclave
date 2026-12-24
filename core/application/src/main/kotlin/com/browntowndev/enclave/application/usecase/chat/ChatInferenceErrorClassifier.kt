package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.error.InferenceBusyException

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
                mapAllowanceExhausted(normalized),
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

}
