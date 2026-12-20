package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.BuildConfig
import com.browntowndev.enclave.domain.model.cac.normalizeCacMcpUrl
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Debug-build [CacDaemonOverrideProvider]. Reads Gradle properties
 * `cacDaemonUrlOverride` and `cacDaemonPasswordOverride` through
 * debug-only BuildConfig fields. Blank values mean no override.
 * Invalid URLs are treated as no override so a bad local property
 * cannot take down the gateway path.
 */
@Singleton
class DebugCacDaemonOverrideProvider
    @Inject
    constructor() : CacDaemonOverrideProvider {
        override fun override(): CacDaemonOverride? {
            val url = BuildConfig.CAC_DAEMON_URL_OVERRIDE.trim()
            val password = BuildConfig.CAC_DAEMON_PASSWORD_OVERRIDE.trim()
            if (url.isEmpty() || password.isEmpty()) return null
            val mcpUrl = runCatching { normalizeCacMcpUrl(url) }.getOrNull() ?: return null
            return CacDaemonOverride(mcpUrl = mcpUrl, bearerToken = password)
        }
    }
