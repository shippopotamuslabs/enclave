package com.browntowndev.enclave.core.infrastructure.data.entitlement

import com.browntowndev.enclave.application.port.billing.CheckoutSessionPort
import com.browntowndev.enclave.core.infrastructure.data.remote.callablePayloadMap
import com.browntowndev.enclave.core.infrastructure.data.remote.callableUrl
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FirebaseCheckoutSessionPort
    @Inject
    constructor(
        private val functions: FirebaseFunctions,
    ) : CheckoutSessionPort {
        override suspend fun createCheckoutUrl(): Result<String> =
            suspendRunCatching {
                val result =
                    functions
                        .getHttpsCallable(CALLABLE_NAME)
                        .call(emptyMap<String, Any>())
                        .await()
                val payload = callablePayloadMap(result.data, CALLABLE_NAME)
                val url = callableUrl(payload, CALLABLE_NAME, RESPONSE_URL)
                require(url.startsWith(HTTPS_PREFIX)) { "createCheckoutSession response url is not https" }
                url
            }

        private companion object {
            const val CALLABLE_NAME = "createCheckoutSession"
            const val RESPONSE_URL = "url"
            const val HTTPS_PREFIX = "https://"
        }
    }
