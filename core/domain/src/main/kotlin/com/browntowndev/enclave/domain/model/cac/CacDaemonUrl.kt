package com.browntowndev.enclave.domain.model.cac

import java.net.URI

private const val HTTPS_SCHEME = "https"

private const val MCP_PATH_SUFFIX = "/mcp"

/**
 * Normalizes a user-configured CAC daemon base URL into the MCP endpoint URL.
 *
 * Requires HTTPS (the bearer password must never cross plaintext HTTP), a
 * non-blank host, and no userinfo, query, or fragment. A trailing `/mcp` path
 * segment is appended when the configured URL does not already end with one.
 * Pure string/URI logic so every layer can share it (ENC-388).
 *
 * @throws CacRemoteException.InvalidUrl when the URL fails validation.
 */
fun normalizeCacMcpUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    val parsed = runCatching { URI(trimmed) }.getOrElse { throw CacRemoteException.InvalidUrl }
    val schemeInvalid = parsed.scheme?.lowercase() != HTTPS_SCHEME
    val hostInvalid = parsed.host.isNullOrBlank()
    val partsInvalid = parsed.userInfo != null || parsed.query != null || parsed.fragment != null
    if (schemeInvalid || hostInvalid || partsInvalid) {
        throw CacRemoteException.InvalidUrl
    }
    val canonical = trimmed.trimEnd('/')
    return if (canonical.endsWith(MCP_PATH_SUFFIX)) canonical else canonical + MCP_PATH_SUFFIX
}

/**
 * Host portion of [rawUrl] for display/copy, or null when unparseable.
 * Never carries credentials (userinfo is rejected by normalization, and
 * only the host component is returned). Shared by settings and chat
 * presentation (ENC-384 review): one parsing definition, two callers.
 */
fun cacDaemonHost(rawUrl: String): String? = runCatching { URI(rawUrl.trim()).host }.getOrNull()
