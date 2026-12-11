package com.browntowndev.enclave.core.infrastructure.inference

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object OutboundUrlSecurity {
    fun requireHttpsHttpUrl(
        url: String,
        label: String,
    ): HttpUrl {
        val parsed = url.trim().toHttpUrlOrNull()
        require(parsed != null && parsed.isHttps) {
            "Invalid $label: HTTPS URL required"
        }
        val validUrl = checkNotNull(parsed)
        require(validUrl.username.isEmpty() && validUrl.password.isEmpty()) {
            "Invalid $label: embedded URL credentials are not allowed"
        }
        return validUrl
    }

    fun requireHttpsUrl(
        url: String,
        label: String,
    ): String {
        val trimmed = url.trim()
        requireHttpsHttpUrl(trimmed, label)
        return trimmed
    }

    fun toWebSocketUrl(
        rawBaseUrl: String,
        label: String,
    ): String =
        requireHttpsHttpUrl(rawBaseUrl, label)
            .toString()
            .trimEnd('/')
            .replaceFirst("https://", "wss://")
}
