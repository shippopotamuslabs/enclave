package com.browntowndev.enclave.core.infrastructure.inference.fal

import com.browntowndev.enclave.domain.model.media.ModelGenerationOutputSchema
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Base64
import javax.inject.Inject

/**
 * fal HTTP helpers retained after ENC-1165/1168: the media-URL
 * extraction / byte-resolution helpers parse the final fal result JSON
 * the Provided media functions return and download the resulting media
 * bytes (no API key, no API semantics). Direct queue submission/polling
 * and the direct fal TTS sync lane (`runSync`) are gone — generation
 * and speech run server-side.
 */
open class FalService
    @Inject
    constructor(
        private val okHttpClient: OkHttpClient,
    ) {
        open suspend fun downloadBytes(url: String): ByteArray = downloadBytesWithRetry(url)

        private suspend fun downloadBytesWithRetry(url: String): ByteArray {
            val validatedUrl = FalUrlValidator.requireHttpsUrl(url.normalizeMediaUrl(), "fal media URL")
            val request =
                Request
                    .Builder()
                    .url(validatedUrl)
                    .get()
                    .build()
            return executeBytes(
                request,
                failurePrefix = "fal media download failed",
                retryOnTransient = true,
            )
        }

        open suspend fun resolveMediaBytes(url: String): ByteArray =
            if (url.startsWith(DATA_URI_PREFIX)) {
                val commaIndex = url.indexOf(',')
                if (commaIndex == -1) {
                    throw IllegalStateException("Malformed data URI: missing comma separator")
                }
                val payload = url.substring(commaIndex + 1)
                if (payload.isEmpty()) {
                    throw IllegalStateException("Malformed data URI: empty payload")
                }
                try {
                    val decoded = Base64.getDecoder().decode(payload)
                    if (decoded.isEmpty()) {
                        throw IllegalStateException("Malformed data URI: decoded content is empty")
                    }
                    decoded
                } catch (e: IllegalArgumentException) {
                    throw IllegalStateException("Malformed data URI: invalid base64 payload", e)
                }
            } else {
                downloadBytesWithRetry(url)
            }

        open fun mediaUrls(
            response: JsonObject,
            outputSchema: ModelGenerationOutputSchema? = null,
        ): List<String> = FalResponseMediaUrls.mediaUrls(response, outputSchema)

        open fun primaryMediaUrls(
            response: JsonObject,
            outputSchema: ModelGenerationOutputSchema? = null,
        ): List<String> = FalResponseMediaUrls.primaryMediaUrls(response, outputSchema)

        open fun primaryVideoUrls(
            response: JsonObject,
            outputSchema: ModelGenerationOutputSchema? = null,
        ): List<String> = FalResponseMediaUrls.primaryVideoUrls(response, outputSchema)

        private suspend fun executeBytes(
            request: Request,
            failurePrefix: String,
            retryOnTransient: Boolean = false,
        ): ByteArray {
            val maxAttempts = if (retryOnTransient) MAX_RETRY_ATTEMPTS else 1
            var lastError: IllegalStateException? = null
            repeat(maxAttempts) { attempt ->
                if (attempt > 0) delay(RETRY_BACKOFF_MILLIS * attempt)
                when (val result = readBytesResponse(request, failurePrefix, retryOnTransient)) {
                    is BytesCallResult.Success -> return result.body
                    is BytesCallResult.Retry -> lastError = result.error
                    is BytesCallResult.Fatal -> throw result.error
                }
            }
            throw lastError ?: IllegalStateException(failurePrefix)
        }

        private fun readBytesResponse(
            request: Request,
            failurePrefix: String,
            retryOnTransient: Boolean,
        ): BytesCallResult =
            okHttpClient.newCall(request).execute().use { response ->
                val body = response.body.bytes()
                if (response.isSuccessful) {
                    return BytesCallResult.Success(body)
                }
                val error = IllegalStateException("$failurePrefix: ${response.code}")
                if (retryOnTransient && response.code.isTransientHttpStatus()) {
                    BytesCallResult.Retry(error)
                } else {
                    BytesCallResult.Fatal(error)
                }
            }

        private sealed interface BytesCallResult {
            data class Success(
                val body: ByteArray,
            ) : BytesCallResult

            data class Retry(
                val error: IllegalStateException,
            ) : BytesCallResult

            data class Fatal(
                val error: IllegalStateException,
            ) : BytesCallResult
        }

        private fun String.normalizeMediaUrl(): String = if (startsWith("//")) "https:$this" else this

        private fun Int.isTransientHttpStatus(): Boolean = this == HTTP_TOO_MANY_REQUESTS || this == HTTP_SERVICE_UNAVAILABLE

        companion object {
            private const val DATA_URI_PREFIX = "data:"

            private const val MAX_RETRY_ATTEMPTS = 3
            private const val RETRY_BACKOFF_MILLIS = 1_000L
            private const val HTTP_TOO_MANY_REQUESTS = 429
            private const val HTTP_SERVICE_UNAVAILABLE = 503
        }
    }

internal fun JsonObject.optionalString(name: String): String? = get(name)?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
