package com.browntowndev.enclave.application.port.inference

/**
 * Supplies the signed-in user's Firebase ID token for Provided (proxy)
 * inference requests (ENC-1148). Returns null when nobody is signed in;
 * callers must not invent a token.
 */
fun interface ProvidedInferenceTokenPort {
    suspend fun idToken(): String?
}

/**
 * Supplies the inference-proxy endpoint URL, or null when it cannot be
 * derived (dark builds). Mirrors the CAC gateway URL pattern: derived
 * from the shipped Firebase project id, which is not a credential.
 */
fun interface ProvidedInferenceEndpointPort {
    fun endpointUrl(): String?
}
