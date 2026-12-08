package com.browntowndev.enclave.domain.util

import java.net.URI
import java.util.Locale

/**
 * Extracts and normalizes HTTP(S) URLs for provenance tracking so `web_extract`
 * can only target URLs explicitly supplied by the user or returned by `web_search`.
 */
object ExtractUrlProvenance {
    private val HTTP_URL_REGEX = Regex("""https?://[^\s<>"'\[\]{}|\\^`]+""", RegexOption.IGNORE_CASE)
    private val TRAILING_PUNCTUATION = setOf('.', ',', ';', ':', '!', '?')

    /**
     * Normalizes an HTTP/HTTPS URL by lowercasing scheme and host, stripping default ports
     * and `#fragment`, and normalizing a bare `/` path to empty while preserving path and
     * exact query parameters. Returns `null` if [rawUrl] is not a valid HTTP(S) URL.
     */
    fun normalizeUrl(rawUrl: String): String? {
        val candidate = rawUrl.trim().takeIf { it.isNotEmpty() } ?: return null
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT)?.takeIf { it == "http" || it == "https" }
        val host = uri.host?.takeIf { it.isNotBlank() && uri.rawUserInfo == null }?.lowercase(Locale.ROOT)
        if (scheme == null || host == null) return null

        val port = uri.port
        val includePort =
            port != -1 &&
                !((scheme == "http" && port == DEFAULT_HTTP_PORT) || (scheme == "https" && port == DEFAULT_HTTPS_PORT))
        val authority = if (includePort) "$host:$port" else host
        val rawPath = uri.rawPath.orEmpty().let { if (it == "/") "" else it }
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        return "$scheme://$authority$rawPath$query"
    }

    /**
     * Extracts all valid normalized HTTP(S) URLs appearing inside arbitrary user-provided [text].
     */
    fun extractHttpUrls(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return HTTP_URL_REGEX
            .findAll(text)
            .mapNotNull { match -> normalizeUrl(trimTrailingPunctuation(match.value)) }
            .distinct()
            .toList()
    }

    private fun trimTrailingPunctuation(token: String): String {
        var current = token
        while (current.isNotEmpty()) {
            val last = current.last()
            val shouldTrim =
                last in TRAILING_PUNCTUATION ||
                    (last == ')' && current.count { it == ')' } > current.count { it == '(' })
            if (!shouldTrim) break
            current = current.dropLast(1)
        }
        return current
    }

    private const val DEFAULT_HTTP_PORT = 80
    private const val DEFAULT_HTTPS_PORT = 443
}
