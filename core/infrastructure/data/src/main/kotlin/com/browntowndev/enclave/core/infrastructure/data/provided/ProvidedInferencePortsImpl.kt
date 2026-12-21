package com.browntowndev.enclave.core.infrastructure.data.provided

import android.content.Context
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceEndpointPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.ProvidedUsageEndpointPort
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.infrastructure.data.cloudFunctionsUrl
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Derives the Gen 2 `inferenceProxy` function URL for [projectId]
 * (ENC-1148), mirroring `cacGatewayUrl`: the project id comes from the
 * Firebase app config shipped with the APK; it is not a credential.
 */
fun inferenceProxyUrl(projectId: String): String = cloudFunctionsUrl(projectId, "inferenceProxy")

/** Derives the Gen 2 `providedUsage` function URL for [projectId] (ENC-1155). */
fun providedUsageUrl(projectId: String): String = cloudFunctionsUrl(projectId, "providedUsage")

/**
 * Production [ProvidedInferenceTokenPort]: delegates to the existing
 * [FirebaseIdTokenProvider] (the CAC gateway's token source) so Provided
 * inference reuses the one Firebase ID-token path.
 */
@Singleton
class FirebaseProvidedInferenceTokenPort
    @Inject
    constructor(
        private val idTokenProvider: FirebaseIdTokenProvider,
    ) : ProvidedInferenceTokenPort {
        override suspend fun idToken(): String? = idTokenProvider.idToken()
    }

/**
 * Production [ProvidedInferenceEndpointPort]: derives the proxy URL from
 * the default Firebase app's project id via
 * [FirebaseAvailability.configBackedProjectId]. Returns null on dark
 * builds; callers treat null as not configured.
 */
@Singleton
class FirebaseProvidedInferenceEndpointPort
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : ProvidedInferenceEndpointPort {
        override fun endpointUrl(): String? =
            FirebaseAvailability.configBackedProjectId(context)?.let(::inferenceProxyUrl)
    }

/**
 * Production [ProvidedUsageEndpointPort] (ENC-1155): derives the
 * `providedUsage` URL the same way as the inference-proxy endpoint.
 */
@Singleton
class FirebaseProvidedUsageEndpointPort
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : ProvidedUsageEndpointPort {
        override fun endpointUrl(): String? =
            FirebaseAvailability.configBackedProjectId(context)?.let(::providedUsageUrl)
    }
