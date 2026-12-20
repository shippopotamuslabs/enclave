package com.browntowndev.enclave.core.infrastructure.inference

import java.util.Locale

/**
 * Escapes a string for embedding inside a JSON string literal.
 *
 * Shared internal helper for the inference module (ENC-791), used by
 * LocalToolResultPolicy and ConversationErrorMapper. The copies that lived
 * in those two callers escaped only backslash and quote and so produced
 * invalid JSON for values containing newlines, carriage returns, tabs, or
 * other control characters. This is not a domain concern, so it does not
 * live in :core:domain.
 */
internal fun escapeJson(value: String): String =
    buildString(value.length) {
        for (char in value) {
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else ->
                    if (char.code < 0x20) {
                        append(String.format(Locale.US, "\\u%04x", char.code))
                    } else {
                        append(char)
                    }
            }
        }
    }
