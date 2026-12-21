package com.browntowndev.enclave.core.infrastructure.inference.tts

import com.browntowndev.enclave.application.port.inference.PROVIDED_TTS_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpSupport
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Shared Provided-TTS HTTP core (ENC-1158): opens a speech request
 * against the user-authed `providedTts` Gen 2 function and hands the
 * live [Response] to the caller, who owns (and must close) it.
 *
 * Mirrors the BYOK OpenAI speech contract the server proxies
 * (`POST /v1/audio/speech` body shape) but authenticates with the
 * signed-in Firebase ID token — never a user API key, which this
 * provider does not have. Failures before the first audio byte throw
 * [ProvidedInferenceException] with the server status mapped
 * distinctly (401 unauthenticated, 402 allowance exhausted, 403
 * entitlement required, 429 rate limited, everything else upstream
 * with its status+code preserved, including 503 `tts_not_configured`
 * and 502 `upstream_error`). Input text, voice, and the token are
 * never logged.
 */
class ProvidedTtsClient(
    private val tokenPort: ProvidedInferenceTokenPort,
    private val endpointPort: ProvidedEndpointsPort,
    private val okHttpClient: OkHttpClient,
    private val loggingPort: LocalLoggingPort,
) {
    @Serializable
    private data class SpeechRequest(
        val model: String,
        val input: String,
        val voice: String,
        val response_format: String,
    )

    /**
     * Opens the speech call and returns its successful [Response].
     * The [format] is `mp3` for the Media3/batch seams and `pcm` for
     * the low-latency streaming seam, mirroring the BYOK OpenAI pair.
     */
    suspend fun openSpeech(
        text: String,
        voice: String,
        modelId: String?,
        format: String,
    ): Response {
        val (idToken, endpoint) = resolveTokenAndEndpoint()

        val body =
            Json
                .encodeToString(
                    SpeechRequest.serializer(),
                    SpeechRequest(
                        model = modelId?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL,
                        input = text,
                        voice = voice,
                        response_format = format,
                    ),
                ).toRequestBody("application/json".toMediaType())

        val request =
            Request
                .Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $idToken")
                .post(body)
                .build()

        val response = ProvidedHttpSupport.executeCall(okHttpClient.newCall(request))
        if (response.isSuccessful) {
            return response
        }
        val exception = mapHttpError(response)
        response.close()
        throw exception
    }

    /** Pre-first-byte gates: signed-in token first, then endpoint config. */
    private suspend fun resolveTokenAndEndpoint(): Pair<String, String> {
        val idToken =
            tokenPort.idToken()?.takeIf { it.isNotBlank() }
                ?: throw ProvidedInferenceException.Unauthenticated()
        val endpoint =
            endpointPort.url(PROVIDED_TTS_FUNCTION)?.takeIf { it.isNotBlank() }
                ?: throw ProvidedInferenceException.Upstream(HTTP_NOT_CONFIGURED, CODE_NOT_CONFIGURED)
        return idToken to endpoint
    }

    private suspend fun mapHttpError(response: Response): ProvidedInferenceException {
        val info = ProvidedHttpSupport.readErrorInfo(response, loggingPort, TAG)
        loggingPort.warning(TAG, "Provided TTS HTTP ${response.code} code=${info.code}")
        return when {
            response.code == HTTP_UNAUTHORIZED || info.code == "unauthenticated" ->
                ProvidedInferenceException.Unauthenticated()

            response.code == HTTP_PAYMENT_REQUIRED || info.code == "allowance_exhausted" ->
                ProvidedInferenceException.AllowanceExhausted()

            response.code == HTTP_FORBIDDEN || info.code == "entitlement_required" ->
                ProvidedInferenceException.EntitlementRequired(info.code.ifBlank { "entitlement_required" })

            response.code == HTTP_TOO_MANY_REQUESTS || info.code == "rate_limited" ->
                ProvidedInferenceException.RateLimited()

            else -> ProvidedInferenceException.Upstream(response.code, info.code.ifBlank { "upstream_error" })
        }
    }

    companion object {
        private const val TAG = "ProvidedTtsClient"
        private const val DEFAULT_MODEL = "tts-1"
        private const val CODE_NOT_CONFIGURED = "tts_not_configured"
        private const val HTTP_NOT_CONFIGURED = 503
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_PAYMENT_REQUIRED = 402
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_TOO_MANY_REQUESTS = 429
    }
}
