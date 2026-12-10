package com.browntowndev.enclave.core.infrastructure.inference.fal

import com.browntowndev.enclave.core.infrastructure.inference.OutboundUrlSecurity
import java.util.Locale

internal object FalUrlValidator {
    private val ALLOWED_EXACT_HOSTS = setOf("queue.fal.run", "fal.run", "fal.ai")
    private const val ALLOWED_SUBDOMAIN_SUFFIX = ".fal.ai"

    fun requireHttpsUrl(
        url: String,
        label: String,
    ): String = OutboundUrlSecurity.requireHttpsUrl(url, label)

    fun requireAllowedFalQueueUrl(
        url: String,
        label: String,
    ): String {
        val parsed = OutboundUrlSecurity.requireHttpsHttpUrl(url, label)
        val normalizedHost = parsed.host.trimEnd('.').lowercase(Locale.ROOT)
        val isAllowedHost =
            normalizedHost in ALLOWED_EXACT_HOSTS ||
                (normalizedHost.endsWith(ALLOWED_SUBDOMAIN_SUFFIX) && normalizedHost.length > ALLOWED_SUBDOMAIN_SUFFIX.length)
        require(isAllowedHost) {
            "Invalid $label: host '${parsed.host}' is not an allowlisted Fal endpoint"
        }
        return url.trim()
    }
}
