package com.browntowndev.enclave.core.infrastructure.inference

import okhttp3.OkHttpClient

/**
 * Returns a copy of this [OkHttpClient] with automatic HTTP and HTTPS redirects disabled,
 * or this instance unchanged if both redirect flags are already `false`.
 */
fun OkHttpClient.withRedirectsDisabled(): OkHttpClient =
    if (!followRedirects && !followSslRedirects) {
        this
    } else {
        newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

/**
 * Returns a copy of this [OkHttpClient] with automatic redirects disabled and [SafeRedirectInterceptor]
 * installed, or this instance unchanged if already configured equivalently.
 */
fun OkHttpClient.withSafeRedirects(): OkHttpClient {
    val hasSafeInterceptor = interceptors.any { it is SafeRedirectInterceptor }
    return if (!followRedirects && !followSslRedirects && hasSafeInterceptor) {
        this
    } else {
        newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .apply {
                if (!hasSafeInterceptor) {
                    // Run before downstream application interceptors so redirect handling wraps any test/proxy interceptors.
                    interceptors().add(0, SafeRedirectInterceptor())
                }
            }.build()
    }
}
