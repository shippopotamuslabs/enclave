package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.inference.ModelApiTransportHeuristics

/**
 * Maps host model-transport failures into Rust [`submit_model_turn_failure`] reports.
 */
internal object ModelTurnFailureClassifier {
    fun classify(
        error: Throwable,
        partialOutputChars: Int,
    ): FfiModelTurnFailureReport {
        val message = buildMessage(error)
        val httpStatus = extractHttpStatus(message)
        val errorClass =
            if (hasIllegalStateCause(error) || isPermanent(error, message, httpStatus)) {
                FfiModelApiErrorClass.PERMANENT
            } else {
                FfiModelApiErrorClass.TRANSIENT
            }
        return FfiModelTurnFailureReport(
            errorClass = errorClass,
            httpStatus = httpStatus,
            providerCode = extractProviderCode(message),
            message = message,
            hadPartialOutput = partialOutputChars > 0,
            partialOutputChars = partialOutputChars.coerceAtLeast(0).toUInt(),
            retryAfterMs = extractRetryAfterMs(message),
        )
    }

    private fun buildMessage(error: Throwable): String {
        val root = generateSequence(error) { it.cause }.last()
        return buildString {
            append(root::class.simpleName ?: "Error")
            root.message?.let { append(": ").append(it) }
            if (error !== root) {
                error.message?.let { append(" [").append(it).append(']') }
            }
        }
    }

    // Pattern order is this classifier's own (ENC-791): code[=:] first (no
    // word boundary, unlike the chat classifier), then the shared HTTP and
    // bare-prefix patterns. There is no status= form here.
    private val HTTP_STATUS_PATTERNS =
        listOf(
            Regex("""code[=:]\s*(\d{3})""", RegexOption.IGNORE_CASE),
            ModelApiTransportHeuristics.HTTP_STATUS_WORD_REGEX,
            ModelApiTransportHeuristics.BARE_STATUS_PREFIX_REGEX,
        )

    private fun extractHttpStatus(message: String): UShort? =
        ModelApiTransportHeuristics.extractHttpStatus(message, HTTP_STATUS_PATTERNS)?.toUShort()

    private fun extractProviderCode(message: String): String? {
        val match =
            Regex("""provider_code[=:]\s*"?([^",}\s]+)"?""", RegexOption.IGNORE_CASE)
                .find(message)
        return match?.groupValues?.getOrNull(1)
    }

    private fun extractRetryAfterMs(message: String): ULong? {
        val match =
            Regex("""retry[-_ ]after[=:]\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(message)
        return match?.groupValues?.getOrNull(1)?.toULongOrNull()
    }

    private fun hasIllegalStateCause(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.any { it is IllegalStateException }

    private fun isPermanent(
        error: Throwable,
        message: String,
        httpStatus: UShort?,
    ): Boolean =
        !ModelApiTransportHeuristics.shouldRetryModelApiFailure(
            error = error,
            normalizedMessage = message.lowercase(),
            httpStatus = httpStatus?.toInt(),
        )
}
