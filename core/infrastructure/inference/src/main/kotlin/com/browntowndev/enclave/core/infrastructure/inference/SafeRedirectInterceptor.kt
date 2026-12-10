package com.browntowndev.enclave.core.infrastructure.inference

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.net.ProtocolException

/**
 * Handles HTTP redirects manually so cross-origin redirects strip sensitive auth headers
 * (including custom API key headers like `x-goog-api-key` and `x-api-key`) and never follow
 * HTTPS-to-HTTP downgrades.
 */
class SafeRedirectInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var currentRequest = chain.request()
        var redirectCount = 0

        while (true) {
            val response = chain.proceed(currentRequest)
            if (response.code !in REDIRECT_STATUS_CODES) {
                return response
            }

            val location = response.header(HEADER_LOCATION) ?: return response
            val nextUrl = currentRequest.url.resolve(location) ?: return response

            if (currentRequest.url.isHttps && !nextUrl.isHttps) {
                return response
            }

            redirectCount++
            if (redirectCount > MAX_REDIRECTS) {
                response.close()
                throw ProtocolException("Too many follow-up requests: $redirectCount")
            }

            val nextRequest = buildRedirectRequest(currentRequest, nextUrl, response.code) ?: return response
            response.close()
            currentRequest = nextRequest
        }
    }

    private fun buildRedirectRequest(
        previous: Request,
        nextUrl: HttpUrl,
        statusCode: Int,
    ): Request? {
        val maintainMethod = statusCode == HTTP_TEMP_REDIRECT || statusCode == HTTP_PERM_REDIRECT
        val previousMethod = previous.method
        val nextMethod =
            when {
                statusCode == HTTP_SEE_OTHER -> METHOD_GET
                !maintainMethod && previousMethod !in METHODS_PRESERVING_ON_301_302 -> METHOD_GET
                else -> previousMethod
            }

        val keepOriginalBody =
            nextMethod == previousMethod &&
                nextMethod !in METHODS_WITHOUT_BODY &&
                previous.body != null
        if (keepOriginalBody && previous.body?.isOneShot() == true) {
            return null
        }

        val requestBuilder = previous.newBuilder().url(nextUrl)
        if (keepOriginalBody) {
            requestBuilder.method(nextMethod, previous.body)
        } else {
            requestBuilder.method(nextMethod, null)
            BODY_HEADERS.forEach(requestBuilder::removeHeader)
        }

        if (!isSameOrigin(previous.url, nextUrl)) {
            SENSITIVE_HEADERS.forEach(requestBuilder::removeHeader)
        }

        return requestBuilder.build()
    }

    private fun isSameOrigin(
        first: HttpUrl,
        second: HttpUrl,
    ): Boolean =
        first.scheme == second.scheme &&
            first.host.equals(second.host, ignoreCase = true) &&
            first.port == second.port

    private companion object {
        const val MAX_REDIRECTS = 20
        const val HTTP_MULTIPLE_CHOICES = 300
        const val HTTP_MOVED_PERM = 301
        const val HTTP_MOVED_TEMP = 302
        const val HTTP_SEE_OTHER = 303
        const val HTTP_TEMP_REDIRECT = 307
        const val HTTP_PERM_REDIRECT = 308
        const val METHOD_GET = "GET"
        const val METHOD_HEAD = "HEAD"
        const val HEADER_LOCATION = "Location"

        val METHODS_WITHOUT_BODY = setOf(METHOD_GET, METHOD_HEAD)
        val METHODS_PRESERVING_ON_301_302 = setOf(METHOD_GET, METHOD_HEAD)

        val REDIRECT_STATUS_CODES =
            setOf(
                HTTP_MULTIPLE_CHOICES,
                HTTP_MOVED_PERM,
                HTTP_MOVED_TEMP,
                HTTP_SEE_OTHER,
                HTTP_TEMP_REDIRECT,
                HTTP_PERM_REDIRECT,
            )

        val BODY_HEADERS = listOf("Transfer-Encoding", "Content-Length", "Content-Type")

        val SENSITIVE_HEADERS =
            listOf(
                "Authorization",
                "Proxy-Authorization",
                "x-goog-api-key",
                "x-api-key",
                "api-key",
                "x-auth-token",
                "Cookie",
            )
    }
}
