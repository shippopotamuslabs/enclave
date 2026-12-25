package com.browntowndev.enclave.application.port.billing

/** Starts a Stripe checkout session for the signed-in user and returns its hosted URL. */
interface CheckoutSessionPort {
    suspend fun createCheckoutUrl(): Result<String>
}
