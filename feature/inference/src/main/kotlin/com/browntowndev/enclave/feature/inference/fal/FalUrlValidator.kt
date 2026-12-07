package com.browntowndev.enclave.feature.inference.fal

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

internal object FalUrlValidator {
    private val ALLOWED_EXACT_HOSTS = setOf("queue.fal.run", "fal.run", "fal.ai")
    private const val ALLOWED_SUBDOMAIN_SUFFIX = ".fal.ai"

    fun requireHttpsUrl(
        url: String,
        label: String,
    ): String {
        val trimmed = url.trim()
        val parsed = trimmed.toHttpUrlOrNull()
        require(parsed != null && parsed.isHttps) {
            "Invalid $label: HTTPS URL required"
        }
        require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
            "Invalid $label: embedded URL credentials are not allowed"
        }
        return trimmed
    }

    fun requireAllowedFalQueueUrl(
        url: String,
        label: String,
    ): String {
        val trimmed = requireHttpsUrl(url, label)
        val parsed = checkNotNull(trimmed.toHttpUrlOrNull())
        val normalizedHost = parsed.host.trimEnd('.').lowercase(Locale.ROOT)
        val isAllowedHost =
            normalizedHost in ALLOWED_EXACT_HOSTS ||
                (normalizedHost.endsWith(ALLOWED_SUBDOMAIN_SUFFIX) && normalizedHost.length > ALLOWED_SUBDOMAIN_SUFFIX.length)
        require(isAllowedHost) {
            "Invalid $label: host '${parsed.host}' is not an allowlisted Fal endpoint"
        }
        return trimmed
    }
}
