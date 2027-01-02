package com.browntowndev.enclave.core.infrastructure.data.provided

import android.content.Context
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.infrastructure.data.cloudFunctionsUrl
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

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
 * Production [ProvidedEndpointsPort] (ENC-1148, ENC-1155): derives any
 * Provided Gen 2 function URL (`inferenceGateway`, `providedUsage`) from
 * the default Firebase app's project id via
 * [FirebaseAvailability.configBackedProjectId]. The project id ships in
 * the APK config and is not a credential. Returns null on dark builds;
 * callers treat null as not configured.
 */
@Singleton
class FirebaseProvidedEndpointsPort
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : ProvidedEndpointsPort {
        override fun url(functionName: String): String? =
            FirebaseAvailability.configBackedProjectId(context)?.let { projectId ->
                cloudFunctionsUrl(projectId, functionName)
            }
    }
