package com.browntowndev.enclave.domain.util.telemetry

import java.util.Collections
import java.util.IdentityHashMap

/**
 * Scrubs common PII and secret/token patterns from telemetry and log fields before persistence or remote upload.
 */
object TelemetryPiiScrubber {
    private const val MAX_EXCEPTION_MESSAGE_CHARS = 512
    internal const val MAX_EXCEPTION_DEPTH = 8
    internal const val MAX_SUPPRESSED_PER_THROWABLE = 10
    internal const val MAX_TOTAL_THROWABLE_NODES = 32

    private val emailPattern =
        Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val unixPathPattern =
        Regex("""/(?:home|Users|var|tmp|data|storage)[^\s"'\\]*""")
    private val creditCardPattern =
        Regex(
            """\b(?:(?:\d{4}[\s-]?){3}\d{1,4}|3[47]\d{2}[\s-]?\d{6}[\s-]?\d{5})\b""",
        )
    private val authHeaderPattern =
        Regex(
            """(?i)\b(?:Authorization|Proxy-Authorization)\s*[:=]\s*(?:(?:Bearer|Basic|Key)\s+)?\S+""",
        )

    private val jwtPattern =
        Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\b""")
    private val bearerOrKeyTokenPattern =
        Regex(
            """(?<![A-Za-z0-9_])(?:Bearer\s+[A-Za-z0-9._~+/=-]{8,}|Key\s+[A-Za-z0-9._:/+-]{8,})""",
        )
    private val secretKeyValuePattern =
        Regex(
            """(?i)\b(?:x-goog-api-key|x-api-key|api[_-]?key|""" +
                """access[_-]?token|refresh[_-]?token|secret[_-]?key)\s*[:=]\s*["']?[A-Za-z0-9._:/+=-]{6,}["']?""",
        )
    private val knownTokenPrefixPattern =
        Regex(
            """\b(?:sk-(?:proj-|ant-|live-|test-)?[A-Za-z0-9_-]{12,}|""" +
                """AIza[0-9A-Za-z_-]{20,}|glc_[A-Za-z0-9+/=_-]{12,}|""" +
                """(?:tvly-|ghp_|gho_|ghu_|ghs_|ghr_|xai-)[A-Za-z0-9_-]{12,})\b""",
        )

    fun scrub(value: String?): String? {
        if (value.isNullOrBlank()) {
            return value
        }
        return value
            .replace(authHeaderPattern, REDACTED_SECRET)
            .replace(secretKeyValuePattern, REDACTED_SECRET)
            .replace(bearerOrKeyTokenPattern, REDACTED_SECRET)
            .replace(jwtPattern, REDACTED_SECRET)
            .replace(knownTokenPrefixPattern, REDACTED_SECRET)
            .replace(emailPattern, REDACTED_EMAIL)
            .replace(creditCardPattern, REDACTED_CARD)
            .replace(unixPathPattern, REDACTED_PATH)
    }

    /**
     * Returns a sanitized [Throwable] copy whose message, cause chain, and suppressed exceptions
     * have PII/secrets redacted and oversized error bodies truncated, while preserving original
     * class names and stack traces.
     */
    fun sanitizeThrowable(throwable: Throwable): Throwable {
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        return sanitizeThrowableInternal(throwable, depth = 0, visited = visited)
    }

    private fun sanitizeThrowableInternal(
        throwable: Throwable,
        depth: Int,
        visited: MutableSet<Throwable>,
    ): Throwable {
        visited.add(throwable)
        val renderedMessage = formatSanitizedMessage(throwable)
        val sanitizedCause =
            if (depth < MAX_EXCEPTION_DEPTH && visited.size < MAX_TOTAL_THROWABLE_NODES) {
                throwable.cause
                    ?.takeIf { it !in visited }
                    ?.let { cause -> sanitizeThrowableInternal(cause, depth + 1, visited) }
            } else {
                null
            }

        val sanitized =
            SanitizedTelemetryException(renderedMessage, sanitizedCause).apply {
                stackTrace = throwable.stackTrace
            }
        if (depth < MAX_EXCEPTION_DEPTH) {
            attachSanitizedSuppressed(throwable, sanitized, depth, visited)
        }
        return sanitized
    }

    private fun formatSanitizedMessage(throwable: Throwable): String {
        val rawMessage = throwable.message?.takeIf { it.isNotBlank() }
        val boundedScrubbed =
            rawMessage
                ?.let { scrub(it).orEmpty() }
                ?.let { scrubbed ->
                    if (scrubbed.length <= MAX_EXCEPTION_MESSAGE_CHARS) {
                        scrubbed
                    } else {
                        scrubbed.take(MAX_EXCEPTION_MESSAGE_CHARS) + "..."
                    }
                }
        return if (boundedScrubbed.isNullOrBlank()) {
            throwable::class.java.name
        } else {
            "${throwable::class.java.name}: $boundedScrubbed"
        }
    }

    private fun attachSanitizedSuppressed(
        source: Throwable,
        target: Throwable,
        depth: Int,
        visited: MutableSet<Throwable>,
    ) {
        source.suppressed
            .asSequence()
            .filter { it !in visited }
            .take(MAX_SUPPRESSED_PER_THROWABLE)
            .takeWhile { visited.size < MAX_TOTAL_THROWABLE_NODES }
            .forEach { suppressed ->
                target.addSuppressed(sanitizeThrowableInternal(suppressed, depth + 1, visited))
            }
    }

    private class SanitizedTelemetryException(
        message: String,
        cause: Throwable?,
    ) : Exception(message, cause)

    const val REDACTED_EMAIL = "[REDACTED_EMAIL]"
    const val REDACTED_CARD = "[REDACTED_CARD]"
    const val REDACTED_PATH = "[REDACTED_PATH]"
    const val REDACTED_SECRET = "[REDACTED_SECRET]"
}
