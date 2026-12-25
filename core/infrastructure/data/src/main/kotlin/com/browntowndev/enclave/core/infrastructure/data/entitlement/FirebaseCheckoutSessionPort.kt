package com.browntowndev.enclave.core.infrastructure.data.entitlement

import com.browntowndev.enclave.application.port.billing.CheckoutSessionPort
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
                val payload =
                    result.data as? Map<*, *>
                        ?: throw IllegalStateException("createCheckoutSession returned a malformed response")
                val url =
                    payload[RESPONSE_URL] as? String
                        ?: throw IllegalStateException("createCheckoutSession response is missing 'url'")
                require(url.isNotBlank()) { "createCheckoutSession response has a blank 'url'" }
                url
            }

        private companion object {
            const val CALLABLE_NAME = "createCheckoutSession"
            const val RESPONSE_URL = "url"
        }
    }
