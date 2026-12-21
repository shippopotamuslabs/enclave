package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.PROVIDED_TRANSCRIPTION_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.inference.ProvidedTranscriptionPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.ProvidedTranscriptionResult
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * HTTP client for the user-authed `providedTranscription` function
 * (ENC-1157): one POST of WAV bytes per utterance, typed failures
 * instead of throwing (signed-out is `SignedOut`, never an invented
 * request), and no logging of audio bytes or transcript contents —
 * only status/code metadata, mirroring the usage client. Cancellation
 * aside, [transcribe] never throws.
 */
@Singleton
class ProvidedTranscriptionClientImpl
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointPort: ProvidedEndpointsPort,
        private val loggingPort: LoggingPort,
        private val okHttpClient: OkHttpClient,
    ) : ProvidedTranscriptionPort {
        override suspend fun transcribe(wavBytes: ByteArray): ProvidedTranscriptionResult =
            try {
                upload(wavBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                loggingPort.warning(TAG, "Provided transcription request failed: ${e.message}")
                ProvidedTranscriptionResult.Unavailable(CODE_NETWORK)
            } catch (e: Exception) {
                loggingPort.warning(TAG, "Provided transcription request failed: ${e.message}")
                ProvidedTranscriptionResult.Unavailable(CODE_UNAVAILABLE)
            }

        private suspend fun upload(wavBytes: ByteArray): ProvidedTranscriptionResult {
            val idToken = tokenPort.idToken()?.takeIf { it.isNotBlank() }
                ?: return ProvidedTranscriptionResult.SignedOut
            val endpoint = endpointPort.url(PROVIDED_TRANSCRIPTION_FUNCTION)?.takeIf { it.isNotBlank() }
                ?: return ProvidedTranscriptionResult.Unavailable(CODE_NOT_CONFIGURED)
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $idToken")
                    .header("Accept", "application/json")
                    .post(wavBytes.toRequestBody(MEDIA_TYPE_WAV))
                    .build()
            val (status, body) = ProvidedHttpSupport.executeText(okHttpClient, request)
            if (status == HTTP_OK) {
                return parseSuccess(body)
                    ?: ProvidedTranscriptionResult.Unavailable(CODE_MALFORMED)
            }
            return mapHttpError(status, body)
        }

        private fun parseSuccess(body: String): ProvidedTranscriptionResult.Success? {
            val root = ProvidedHttpSupport.parseObject(body, loggingPort, TAG) ?: return null
            if ((root["ok"] as? JsonPrimitive)?.contentOrNull != "true") return null
            val text = (root["text"] as? JsonPrimitive)?.contentOrNull ?: return null
            return ProvidedTranscriptionResult.Success(
                text = text,
                language = (root["language"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() },
                durationSeconds = (root["durationSeconds"] as? JsonPrimitive)?.doubleOrNull,
            )
        }

        private fun mapHttpError(
            status: Int,
            body: String,
        ): ProvidedTranscriptionResult {
            val info = ProvidedHttpSupport.parseErrorInfo(status, body, loggingPort, TAG)
            loggingPort.warning(TAG, "Provided transcription HTTP $status code=${info.code}")
            return when {
                status == HTTP_UNAUTHORIZED || info.code == "unauthenticated" ->
                    ProvidedTranscriptionResult.Unauthenticated

                status == HTTP_FORBIDDEN || info.code == "entitlement_required" ->
                    ProvidedTranscriptionResult.EntitlementRequired(info.code.ifBlank { "entitlement_required" })

                status == HTTP_TOO_MANY_REQUESTS || info.code == "rate_limited" ->
                    ProvidedTranscriptionResult.RateLimited

                status == HTTP_PAYMENT_REQUIRED || info.code == "allowance_exhausted" ->
                    ProvidedTranscriptionResult.AllowanceExhausted

                else ->
                    ProvidedTranscriptionResult.Unavailable(info.code.ifBlank { "upstream_error" })
            }
        }

        private companion object {
            const val TAG = "ProvidedTranscription"
            const val HTTP_OK = 200
            const val HTTP_UNAUTHORIZED = 401
            const val HTTP_FORBIDDEN = 403
            const val HTTP_TOO_MANY_REQUESTS = 429
            const val HTTP_PAYMENT_REQUIRED = 402
            const val CODE_NOT_CONFIGURED = "not_configured"
            const val CODE_NETWORK = "network_error"
            const val CODE_MALFORMED = "malformed_response"
            const val CODE_UNAVAILABLE = "unavailable"
            val MEDIA_TYPE_WAV = "audio/wav".toMediaType()
        }
    }
