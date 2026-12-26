package com.browntowndev.enclave.core.infrastructure.inference.media

import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpErrorKind
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpSupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.entitlement.ENTITLEMENT_REQUIRED_ERROR_CODE
import com.browntowndev.enclave.domain.model.entitlement.EntitlementDenial
import com.browntowndev.enclave.domain.model.entitlement.UNAUTHENTICATED_ERROR_CODE
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared transport for the Provided fal media functions (ENC-1164/1165):
 * POSTs the fal-shaped parameter body (plus `credentialId` when the
 * user's fal credential is vaulted) to `providedImageGeneration` /
 * `providedVideoGeneration` with the Firebase ID token, and returns the
 * function's final fal result JSON untouched — the shape the direct
 * queue `response_url` fetch used to return, so existing fal response
 * parsing applies unchanged. The server branches BYOK-vault vs Provided
 * internally; the client never knows which key paid.
 *
 * Transport and error-envelope parsing are shared with the sibling
 * Provided clients via [ProvidedHttpSupport]; failures throw
 * [IllegalStateException] carrying the server envelope code/message
 * (401 unauthenticated, 403 entitlement, 402 allowance, 429
 * rate-limited, 400 invalid, 502 upstream, 503 not configured) or a
 * transport description.
 */
@Singleton
open class ProvidedMediaClient
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointsPort: ProvidedEndpointsPort,
        private val loggingPort: LoggingPort,
        private val okHttpClient: OkHttpClient,
        private val entitlementPort: EntitlementPort,
    ) {
        open suspend fun postResult(
            functionName: String,
            body: JsonObject,
        ): JsonObject {
            val token = requiredToken()
            val endpoint = requiredEndpoint(functionName)

            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $token")
                    .header("Content-Type", "application/json")
                    .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()

            val (statusCode, text) = executeTextOrThrow(request, functionName)
            if (statusCode !in SUCCESS_RANGE) {
                throw httpFailure(statusCode, text)
            }
            return parseResult(text)
        }

        private suspend fun requiredToken(): String =
            tokenPort.idToken()?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException(
                    "Media generation runs through Enclave functions and requires sign-in.",
                )

        private fun requiredEndpoint(functionName: String): String =
            endpointsPort.url(functionName)?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Provided endpoint is not configured for $functionName.")

        private suspend fun executeTextOrThrow(
            request: Request,
            functionName: String,
        ): Pair<Int, String> =
            try {
                ProvidedHttpSupport.executeText(okHttpClient, request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                loggingPort.warning(TAG, "Provided media request failed function=$functionName error=${e.message}")
                throw IllegalStateException("Media generation request failed: ${e.message}", e)
            }

        private fun parseResult(text: String): JsonObject =
            ProvidedHttpSupport.parseObject(text, loggingPort, TAG)
                ?: throw IllegalStateException("Malformed media generation response.")

        private fun httpFailure(
            statusCode: Int,
            body: String,
        ): IllegalStateException {
            val info = ProvidedHttpSupport.parseErrorInfo(statusCode, body, loggingPort, TAG)
            val code =
                info.code.takeIf { it.isNotBlank() }
                    ?: when (info.kind) {
                        ProvidedHttpErrorKind.UNAUTHENTICATED -> "unauthenticated"
                        ProvidedHttpErrorKind.KEY_NOT_PROVISIONED -> "key_not_provisioned"
                        ProvidedHttpErrorKind.ENTITLEMENT_REQUIRED -> "entitlement_required"
                        ProvidedHttpErrorKind.ALLOWANCE_EXHAUSTED -> "allowance_exhausted"
                        ProvidedHttpErrorKind.RATE_LIMITED -> "rate_limited"
                        ProvidedHttpErrorKind.UPSTREAM ->
                            when (statusCode) {
                                HTTP_BAD_REQUEST -> "invalid_request"
                                HTTP_SERVICE_UNAVAILABLE -> "not_configured"
                                else -> "upstream_error"
                            }
                    }
            when (info.code) {
                UNAUTHENTICATED_ERROR_CODE ->
                    entitlementPort.reportEntitlementDenial(EntitlementDenial.Unauthenticated)
                ENTITLEMENT_REQUIRED_ERROR_CODE ->
                    entitlementPort.reportEntitlementDenial(EntitlementDenial.SubscriptionRequired)
            }
            val message = info.message.takeIf { it.isNotBlank() } ?: "request failed with HTTP $statusCode"
            return IllegalStateException("Media generation failed ($code): $message")
        }

        private companion object {
            const val TAG = "ProvidedMedia"
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
            val SUCCESS_RANGE = 200..299
            const val HTTP_BAD_REQUEST = 400
            const val HTTP_SERVICE_UNAVAILABLE = 503
        }
    }
