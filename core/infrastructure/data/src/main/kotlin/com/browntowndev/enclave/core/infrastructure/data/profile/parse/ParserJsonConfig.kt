package com.browntowndev.enclave.core.infrastructure.data.profile.parse

import kotlinx.serialization.json.Json

/** Shared lenient Json instance for all export parsers. */
internal val parserJson =
    Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

/** Parses an ISO-8601 timestamp to epoch milliseconds, or null when unparseable. */
internal fun String.parseIso8601Ms(): Long? =
    runCatching {
        java.time.Instant
            .parse(this)
            .toEpochMilli()
    }.getOrNull()
