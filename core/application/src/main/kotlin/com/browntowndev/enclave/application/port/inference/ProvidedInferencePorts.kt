package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult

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

/**
 * Reads the signed-in user's current-month Provided-pool usage
 * (ENC-1155) from the user-authed `providedUsage` function. Returns a
 * sealed [ProvidedMonthlyUsageResult] rather than throwing: signed-out
 * is an ordinary state for this read, and every failure variant stays
 * distinct from a successful zero-usage read.
 */
fun interface ProvidedMonthlyUsagePort {
    suspend fun monthlyUsage(): ProvidedMonthlyUsageResult
}

/**
 * Supplies the `providedUsage` endpoint URL, or null when it cannot be
 * derived (dark builds). Same derivation pattern as
 * [ProvidedInferenceEndpointPort].
 */
fun interface ProvidedUsageEndpointPort {
    fun endpointUrl(): String?
}
