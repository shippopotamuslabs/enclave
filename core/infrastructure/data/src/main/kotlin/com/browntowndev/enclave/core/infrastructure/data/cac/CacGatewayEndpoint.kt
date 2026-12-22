package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.infrastructure.data.cloudFunctionsUrl
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Derives the Gen 2 `cacGateway` function URL for [projectId] (ENC-1030).
 * Mirrors [com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.otlpProxyBaseUrl]:
 * the project id comes from the Firebase app config already shipped with
 * the APK (`google-services.json`); it is not a credential. The gateway
 * function is itself the MCP endpoint, so no `/mcp` suffix is appended.
 */
fun cacGatewayUrl(projectId: String): String = cloudFunctionsUrl(projectId, "cacGateway")

/**
 * Supplies the ENC-1030 gateway URL, or null when it cannot be derived.
 * A fun interface so unit tests can substitute a fixed URL (or null)
 * without a Firebase runtime.
 */
fun interface CacGatewayUrlProvider {
    fun gatewayUrl(): String?
}

/**
 * Production [CacGatewayUrlProvider]: derives the URL from the default
 * Firebase app's project id via [FirebaseAvailability.configBackedProjectId],
 * the canonical config-backed guard. Returns null on dark builds (no
 * config-backed app), when Firebase is not initialized yet, or when the
 * project id is blank; callers treat null as not configured.
 */
@Singleton
class FirebaseCacGatewayUrlProvider
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : CacGatewayUrlProvider {
        override fun gatewayUrl(): String? =
            FirebaseAvailability.configBackedProjectId(context)?.let(::cacGatewayUrl)
    }
