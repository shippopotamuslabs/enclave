package com.browntowndev.enclave.core.infrastructure.data.byok

import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_DELETE_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_ENROLL_FUNCTION
import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.apiProviderForByokVaultServerId
import com.browntowndev.enclave.domain.model.config.byokVaultProviderId
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * HTTP client for the BYOK vault functions (ENC-1159): `byokCredentialEnroll`
 * and `byokCredentialDelete`. Mirrors the Provided clients' discipline —
 * Firebase ID token as bearer (signed-out throws
 * [ProvidedInferenceException.Unauthenticated], never an invented
 * request), endpoint derived from the shipped project id, HTTP failures
 * mapped onto the typed Provided exception vocabulary. The enrolled API
 * key is sent once over the bearer-authed TLS channel and never logged.
 *
 * HTTP classification deliberately mirrors `ProvidedHttpSupport` /
 * `ProvidedHttpErrorKind` in `:core:infrastructure:inference` rather
 * than consuming it: this module must not depend on the inference
 * module (sibling infrastructure modules compose in `:app`, and the
 * inference module drags in the native engines). The mapping semantics
 * stay in lockstep — see [mapHttpError].
 */
@Singleton
class ByokVaultPortImpl
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointPort: ProvidedEndpointsPort,
        private val loggingPort: LoggingPort,
        private val okHttpClient: OkHttpClient,
    ) : ByokVaultPort {
        override suspend fun enroll(
            provider: ApiProvider,
            label: String,
            apiKey: String,
        ): ByokVaultCredential {
            val providerId =
                provider.byokVaultProviderId
                    ?: throw InferenceModelNotConfiguredException(
                        "${provider.displayName} credentials cannot be stored in the BYOK vault.",
                    )
            val text = executeEnroll(providerId, label, apiKey)
            val root = parseObject(text)
            return parseMetadata(root)
                ?: throw ProvidedInferenceException.Upstream(HTTP_OK, "malformed_response")
        }

        override suspend fun enrollWithServerProviderId(
            serverProviderId: String,
            label: String,
            apiKey: String,
        ): String {
            val text = executeEnroll(serverProviderId, label, apiKey)
            val id =
                (parseObject(text)["id"] as? JsonPrimitive)
                    ?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
            return id ?: throw ProvidedInferenceException.Upstream(HTTP_OK, "malformed_response")
        }

        private suspend fun executeEnroll(
            providerId: String,
            label: String,
            apiKey: String,
        ): String {
            val body =
                buildJsonObject {
                    put("provider", providerId)
                    put("label", label)
                    put("apiKey", apiKey)
                }
            return executeAuthorized(BYOK_CREDENTIAL_ENROLL_FUNCTION, body.toString())
        }

        override suspend fun delete(vaultCredentialId: String) {
            val body = buildJsonObject { put("credentialId", vaultCredentialId) }
            try {
                executeAuthorized(BYOK_CREDENTIAL_DELETE_FUNCTION, body.toString())
            } catch (e: ProvidedInferenceException.Upstream) {
                // Idempotent delete: already gone server-side is success.
                if (e.status != HTTP_NOT_FOUND || e.code != CREDENTIAL_NOT_FOUND_CODE) throw e
            }
        }

        private suspend fun buildAuthorizedRequest(
            functionName: String,
            jsonBody: String,
        ): Request {
            val idToken =
                tokenPort.idToken()?.takeIf { it.isNotBlank() }
                    ?: throw ProvidedInferenceException.Unauthenticated()
            val endpoint =
                endpointPort.url(functionName)?.takeIf { it.isNotBlank() }
                    ?: throw InferenceModelNotConfiguredException(
                        "BYOK vault endpoint is not configured.",
                    )
            return Request
                .Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $idToken")
                .header("Accept", "application/json")
                .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()
        }

        private suspend fun executeAuthorized(
            functionName: String,
            jsonBody: String,
        ): String {
            val request = buildAuthorizedRequest(functionName, jsonBody)
            try {
                val response = executeCall(request)
                return response.use { resp ->
                    val text = resp.body.string()
                    if (resp.isSuccessful) {
                        text
                    } else {
                        throw mapHttpError(resp.code, text)
                    }
                }
            } catch (e: IOException) {
                throw ProvidedInferenceException.StreamEndedUnexpectedly(e)
            }
        }

        private suspend fun executeCall(request: Request): Response =
            withContext(Dispatchers.IO) {
                val call = okHttpClient.newCall(request)
                suspendCancellableCoroutine<Response> { cont ->
                    cont.invokeOnCancellation { call.cancel() }
                    try {
                        if (cont.isActive) {
                            val executed = call.execute()
                            cont.resume(executed) { runCatching { executed.close() } }
                        }
                    } catch (e: Throwable) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }
            }

        /**
         * Classification locked to `ProvidedHttpErrorKind.from` in
         * `:core:infrastructure:inference` (see the class doc for why
         * this is a mirror, not a dependency), with one narrowing: an
         * entitlement error requires the `entitlement_required` or
         * `key_not_provisioned` code — a bare 403 with any other code is
         * an upstream error, not an entitlement failure.
         */
        private fun mapHttpError(
            status: Int,
            bodyText: String,
        ): ProvidedInferenceException {
            val (code, message) = parseErrorInfo(bodyText)
            loggingPort.warning(TAG, "BYOK vault HTTP $status code=$code")
            if (message.isNotBlank()) {
                loggingPort.debug(TAG, "BYOK vault error: $message")
            }
            return when {
                status == HTTP_UNAUTHORIZED || code == "unauthenticated" ->
                    ProvidedInferenceException.Unauthenticated()
                status == HTTP_PAYMENT_REQUIRED || code == "allowance_exhausted" ->
                    ProvidedInferenceException.AllowanceExhausted()
                code == "entitlement_required" || code == "key_not_provisioned" ->
                    ProvidedInferenceException.EntitlementRequired(code)
                status == HTTP_TOO_MANY_REQUESTS || code == "rate_limited" ->
                    ProvidedInferenceException.RateLimited()
                else -> ProvidedInferenceException.Upstream(status, code.ifBlank { "upstream_error" })
            }
        }

        private fun parseErrorInfo(bodyText: String): Pair<String, String> {
            val root = parseObject(bodyText)["error"]?.jsonObject ?: return "" to ""
            val code = (root["code"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val message = (root["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            return code to message
        }

        /**
         * Parses enroll metadata. The server provider id is read once
         * and resolved through the domain provider table; a missing or
         * unknown provider yields null (the credential is dropped as
         * malformed) rather than guessing a fallback provider.
         */
        private fun parseMetadata(obj: JsonObject): ByokVaultCredential? {
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val provider =
                apiProviderForByokVaultServerId((obj["provider"] as? JsonPrimitive)?.contentOrNull)
                    ?: return null
            return ByokVaultCredential(
                id = id,
                provider = provider,
                label = (obj["label"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                createdAtMs = (obj["createdAtMs"] as? JsonPrimitive)?.longOrNull ?: 0L,
            )
        }

        private fun parseObject(text: String): JsonObject =
            try {
                Json.parseToJsonElement(text).jsonObject
            } catch (e: Exception) {
                loggingPort.debug(TAG, "BYOK vault non-JSON response: ${e.message}")
                JsonObject(emptyMap())
            }

        private companion object {
            const val TAG = "ByokVault"
            const val HTTP_OK = 200
            const val HTTP_UNAUTHORIZED = 401
            const val HTTP_PAYMENT_REQUIRED = 402
            const val HTTP_NOT_FOUND = 404
            const val HTTP_TOO_MANY_REQUESTS = 429
            const val CREDENTIAL_NOT_FOUND_CODE = "credential_not_found"
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
        }
    }
