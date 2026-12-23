package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.inference.ModelApiTransportHeuristics
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceErrorClassifier.Failure

private const val MAX_CAUSE_CHAIN_DEPTH = 32

private val PREFIX_PATTERNS =
    listOf(
        Regex("""(?i)^sorry, something went wrong\. please try again\.\s*"""),
        Regex("""(?i)^error:\s*"""),
        Regex("""(?i)^agent loop failed:\s*"""),
        Regex("""(?i)^completeSingleTurn failed:\s*"""),
        Regex("""(?i)^model turn failed \((?:transient|permanent)\):\s*"""),
    )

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

internal fun genericFailure(): Failure =
    Failure(
        category = ChatInferenceErrorCategory.GENERIC,
        kind = ChatInferenceFailureKind.GENERIC,
    )

internal fun withProviderDetail(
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

internal fun collectMessages(error: Throwable): String {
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

internal fun scoreMessage(message: String): Int {
    val normalized = normalizeMessage(message)
    var score = normalized.length
    if (normalized.contains("limit", ignoreCase = true)) score += 50
    if (normalized.contains("reset at", ignoreCase = true)) score += 50
    if (ChatInferenceErrorSanitizer.looksLikeStackTrace(normalized)) score -= 1_000
    if (normalized.startsWith("exception=", ignoreCase = true)) score -= 100
    return score
}

internal fun normalizeMessage(rawMessage: String?): String {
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

internal fun extractHttpStatus(message: String): Int? =
    ModelApiTransportHeuristics.extractHttpStatus(message, HTTP_STATUS_PATTERNS)

internal fun extractProviderDetail(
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
