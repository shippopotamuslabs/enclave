package com.browntowndev.enclave.domain.util

/**
 * Shared outcome shape for the domain tool-result parsers: a decoded
 * [Parsed] payload, input that is simply not this format
 * ([NotThisFormat]), or a payload in this format that fails to decode
 * ([Malformed] with a bounded reason, never raw payload content).
 */
sealed interface ParseOutcome<out T> {
    data class Parsed<T>(
        val value: T,
    ) : ParseOutcome<T>

    /** Blank input or valid JSON that is not this parser's shape. */
    data object NotThisFormat : ParseOutcome<Nothing>

    /** A payload in this format that fails to decode. */
    data class Malformed(
        val reason: String,
    ) : ParseOutcome<Nothing>
}

/** The decoded payload, or null for [ParseOutcome.NotThisFormat]/[ParseOutcome.Malformed]. */
fun <T> ParseOutcome<T>.parsedOrNull(): T? = (this as? ParseOutcome.Parsed<T>)?.value

/** The bounded failure reason, or null unless this outcome is [ParseOutcome.Malformed]. */
fun <T> ParseOutcome<T>.malformedReasonOrNull(): String? = (this as? ParseOutcome.Malformed)?.reason
