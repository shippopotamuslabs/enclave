package com.browntowndev.enclave.core.infrastructure.data.byok

import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_DELETE_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_ENROLL_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_LIST_FUNCTION
import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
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
import kotlinx.serialization.json.jsonArray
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
 * HTTP client for the BYOK vault functions (ENC-1159): `byokCredentialEnroll`,
 * `byokCredentialList`, `byokCredentialDelete`. Mirrors the Provided
 * clients' discipline — Firebase ID token as bearer (signed-out throws
 * [ProvidedInferenceException.Unauthenticated], never an invented
 * request), endpoint derived from the shipped project id, HTTP failures
 * mapped onto the typed Provided exception vocabulary. The enrolled API
 * key is sent once over the bearer-authed TLS channel and never logged;
 * list responses are metadata-only by server contract.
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
            val body =
                buildJsonObject {
                    put("provider", providerId)
                    put("label", label)
                    put("apiKey", apiKey)
                }
            val text = executeAuthorized(BYOK_CREDENTIAL_ENROLL_FUNCTION, body.toString())
            val root = parseObject(text)
            return parseMetadata(root, provider)
                ?: throw ProvidedInferenceException.Upstream(HTTP_OK, "malformed_response")
        }

        override suspend fun list(): List<ByokVaultCredential> {
            val text = executeAuthorized(BYOK_CREDENTIAL_LIST_FUNCTION, "{}")
            val root = parseObject(text)
            val credentials = root["credentials"]?.jsonArray ?: return emptyList()
            return credentials.mapNotNull { element ->
                val obj = element.jsonObject
                parseMetadata(obj, fallbackProvider(obj))
            }
        }

        override suspend fun delete(vaultCredentialId: String) {
            val body = buildJsonObject { put("credentialId", vaultCredentialId) }
            executeAuthorized(BYOK_CREDENTIAL_DELETE_FUNCTION, body.toString())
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
                status == HTTP_FORBIDDEN || code == "entitlement_required" ->
                    ProvidedInferenceException.EntitlementRequired(code.ifBlank { "entitlement_required" })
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

        private fun parseMetadata(
            obj: JsonObject,
            fallbackProvider: ApiProvider,
        ): ByokVaultCredential? {
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            return ByokVaultCredential(
                id = id,
                provider = providerFromServerId((obj["provider"] as? JsonPrimitive)?.contentOrNull) ?: fallbackProvider,
                label = (obj["label"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                createdAtMs = (obj["createdAtMs"] as? JsonPrimitive)?.longOrNull ?: 0L,
            )
        }

        private fun fallbackProvider(obj: JsonObject): ApiProvider =
            providerFromServerId((obj["provider"] as? JsonPrimitive)?.contentOrNull)
                ?: ApiProvider.OPENAI

        private fun providerFromServerId(serverId: String?): ApiProvider? =
            when (serverId) {
                "anthropic" -> ApiProvider.ANTHROPIC
                "openai" -> ApiProvider.OPENAI
                "openrouter" -> ApiProvider.OPENROUTER
                "xai" -> ApiProvider.XAI
                "google" -> ApiProvider.GOOGLE
                "zai" -> ApiProvider.ZAI
                "deepseek" -> ApiProvider.DEEPSEEK
                else -> null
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
            const val HTTP_FORBIDDEN = 403
            const val HTTP_TOO_MANY_REQUESTS = 429
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
        }
    }
