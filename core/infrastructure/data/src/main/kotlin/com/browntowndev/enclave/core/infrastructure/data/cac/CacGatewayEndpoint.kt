package com.browntowndev.enclave.core.infrastructure.data.cac

import com.google.firebase.FirebaseApp
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Derives the Gen 2 `cacGateway` function URL for [projectId] (ENC-1030).
 * Mirrors [com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.otlpProxyBaseUrl]:
 * the project id comes from the Firebase app config already shipped with
 * the APK (`google-services.json`); it is not a credential. The gateway
 * function is itself the MCP endpoint, so no `/mcp` suffix is appended.
 */
fun cacGatewayUrl(projectId: String): String =
    "https://us-central1-$projectId.cloudfunctions.net/cacGateway"

/**
 * Supplies the ENC-1030 gateway URL, or null when it cannot be derived.
 * A fun interface so unit tests can substitute a fixed URL (or null)
 * without a Firebase runtime.
 */
fun interface CacGatewayUrlProvider {
    fun gatewayUrl(): String?
}

/**
 * Production [CacGatewayUrlProvider]: reads the project id from the
 * default [FirebaseApp] options. Returns null when no config-backed app
 * is installed (dark builds), when Firebase is not initialized yet, or
 * when the project id is blank; callers treat null as not configured.
 */
@Singleton
class FirebaseCacGatewayUrlProvider
    @Inject
    constructor() : CacGatewayUrlProvider {
        override fun gatewayUrl(): String? =
            runCatching {
                FirebaseApp
                    .getInstance()
                    .options
                    .projectId
                    ?.takeIf { it.isNotBlank() }
                    ?.let(::cacGatewayUrl)
            }.getOrNull()
    }
