package com.browntowndev.enclave.core.infrastructure.data.byok
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_ENROLL_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_UPDATE_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
import com.browntowndev.enclave.domain.model.config.apiProviderForByokVaultServerId
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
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
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal sealed interface VaultUpdateField<out T> {
    data object Unchanged : VaultUpdateField<Nothing>

    data object Clear : VaultUpdateField<Nothing>

    data class Set<T>(
        val value: T,
    ) : VaultUpdateField<T>
}

internal class ByokVaultPortImplDelegate(
    private val tokenPort: ProvidedInferenceTokenPort,
    private val endpointPort: ProvidedEndpointsPort,
    private val okHttpClient: OkHttpClient,
) {
    @Suppress("LongParameterList")
    suspend fun executeEnroll(
        providerId: String,
        label: String,
        apiKey: String,
        supersedesCredentialId: String? = null,
        baseUrl: String? = null,
        openaiApiMode: OpenAiApiMode? = null,
    ): String {
        val body =
            buildJsonObject {
                put("provider", providerId)
                put("label", label)
                put("apiKey", apiKey)
                supersedesCredentialId
                    ?.takeIf { it.isNotBlank() }
                    ?.let { put("supersedesCredentialId", it) }
                baseUrl
                    ?.takeIf { it.isNotBlank() }
                    ?.let { put("baseUrl", it) }
                openaiApiMode?.let { put("openaiApiMode", it.toWire()) }
            }
        return executeAuthorized(BYOK_CREDENTIAL_ENROLL_FUNCTION, body.toString())
    }

    suspend fun executeUpdate(
        vaultCredentialId: String,
        label: VaultUpdateField<String>,
        baseUrl: VaultUpdateField<String>,
        openaiApiMode: VaultUpdateField<OpenAiApiMode>,
    ): String {
        val body =
            buildJsonObject {
                put("credentialId", vaultCredentialId)
                when (label) {
                    VaultUpdateField.Unchanged -> Unit
                    VaultUpdateField.Clear -> put("label", JsonPrimitive(null))
                    is VaultUpdateField.Set -> put("label", label.value)
                }
                when (baseUrl) {
                    VaultUpdateField.Unchanged -> Unit
                    VaultUpdateField.Clear -> put("baseUrl", JsonPrimitive(null))
                    is VaultUpdateField.Set -> put("baseUrl", baseUrl.value)
                }
                when (openaiApiMode) {
                    VaultUpdateField.Unchanged -> Unit
                    VaultUpdateField.Clear -> put("openaiApiMode", JsonPrimitive(null))
                    is VaultUpdateField.Set -> put("openaiApiMode", openaiApiMode.value.toWire())
                }
            }
        return executeAuthorized(BYOK_CREDENTIAL_UPDATE_FUNCTION, body.toString())
    }

    suspend fun buildAuthorizedRequest(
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
            .post(jsonBody.toRequestBody(ByokVaultPortImpl.JSON_MEDIA_TYPE))
            .build()
    }

    suspend fun executeAuthorized(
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

    suspend fun executeCall(request: Request): Response =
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
    fun mapHttpError(
        status: Int,
        bodyText: String,
    ): ProvidedInferenceException {
        val (code, message) = parseErrorInfo(bodyText)
        DebugLog.w(ByokVaultPortImpl.TAG, "BYOK vault HTTP $status code=$code")
        if (message.isNotBlank()) {
            DebugLog.d(ByokVaultPortImpl.TAG, "BYOK vault error: $message")
        }
        return when {
            status == ByokVaultPortImpl.HTTP_UNAUTHORIZED || code == "unauthenticated" ->
                ProvidedInferenceException.Unauthenticated()
            status == ByokVaultPortImpl.HTTP_PAYMENT_REQUIRED || code == "allowance_exhausted" ->
                ProvidedInferenceException.AllowanceExhausted()
            code == "entitlement_required" || code == "key_not_provisioned" ->
                ProvidedInferenceException.EntitlementRequired(code)
            status == ByokVaultPortImpl.HTTP_TOO_MANY_REQUESTS || code == "rate_limited" ->
                ProvidedInferenceException.RateLimited()
            else -> ProvidedInferenceException.Upstream(status, code.ifBlank { "upstream_error" })
        }
    }

    fun parseErrorInfo(bodyText: String): Pair<String, String> {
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
    fun parseMetadata(obj: JsonObject): ByokVaultCredential? {
        val id = (obj["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val provider =
            apiProviderForByokVaultServerId((obj["provider"] as? JsonPrimitive)?.contentOrNull)
                ?: return null
        return ByokVaultCredential(
            id = id,
            provider = provider,
            label = (obj["label"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
            createdAtMs = (obj["createdAtMs"] as? JsonPrimitive)?.longOrNull ?: 0L,
            baseUrl = (obj["baseUrl"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() },
            openaiApiMode = openAiApiModeFromWire((obj["openaiApiMode"] as? JsonPrimitive)?.contentOrNull),
        )
    }

    fun parseObject(text: String): JsonObject =
        try {
            Json.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            DebugLog.d(ByokVaultPortImpl.TAG, "BYOK vault non-JSON response: ${e.message}")
            JsonObject(emptyMap())
        }
}

private fun OpenAiApiMode.toWire(): String =
    when (this) {
        OpenAiApiMode.RESPONSES -> "responses"
        OpenAiApiMode.CHAT_COMPLETIONS -> "chat_completions"
    }

private fun openAiApiModeFromWire(wire: String?): OpenAiApiMode? =
    when (wire) {
        "responses" -> OpenAiApiMode.RESPONSES
        "chat_completions" -> OpenAiApiMode.CHAT_COMPLETIONS
        else -> null
    }
