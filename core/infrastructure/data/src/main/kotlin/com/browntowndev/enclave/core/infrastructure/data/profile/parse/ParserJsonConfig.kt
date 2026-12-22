package com.browntowndev.enclave.core.infrastructure.data.profile.parse

import kotlinx.serialization.json.Json
import java.time.Instant

/** Shared lenient Json instance for all export parsers. */
internal val parserJson =
    Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

/**
 * Parses an ISO-8601 timestamp to epoch milliseconds, or null when unparseable.
 *
 * Single home for the profile export parsers (ENC-921; the three private
 * copies it replaced were identical). Semantics are exactly
 * `Instant.parse(this).toEpochMilli()` in runCatching: `Z` and explicit
 * offsets are accepted and normalized, fractional seconds truncate to
 * millis, and anything else — no offset, date-only, blank, whitespace-padded,
 * bare epoch-millis strings, garbage — reads as null so callers keep the
 * record with an unset `createdAtMs`. No trimming or fallback formats.
 */
internal fun String.parseIso8601Ms(): Long? =
    runCatching {
        Instant
            .parse(this)
            .toEpochMilli()
    }.getOrNull()
