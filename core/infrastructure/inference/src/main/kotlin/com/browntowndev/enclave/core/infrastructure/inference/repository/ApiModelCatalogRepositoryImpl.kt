package com.browntowndev.enclave.core.infrastructure.inference.repository

import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.browntowndev.enclave.application.port.inference.BYOK_MODEL_DISCOVERY_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_FAL_MODEL_CATALOG_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpErrorKind
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpSupport
import com.browntowndev.enclave.core.infrastructure.inference.parseRetryAfterMs
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.byokVaultProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

/**
 * Live model discovery through Enclave functions:
 * - Chat/BYOK providers (ENC-1035): POSTs `{provider, credentialId|apiKey}`
 *   to `byokModelDiscovery` with the signed-in user's ID token; the server
 *   alone chooses the key branch and returns the normalized list.
 * - fal.ai (ENC-1027): POSTs `{credentialId|apiKey?, modelId?}` to
 *   `providedFalModelCatalog`; the server fetches live OpenAPI 3.0/3.1
 *   descriptors with the caller's BYOK fal key when present or the
 *   server-held `FAL_API_KEY` otherwise, failing closed on missing schemas.
 */
@Singleton
class ApiModelCatalogRepositoryImpl
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointsPort: ProvidedEndpointsPort,
        private val okHttpClient: OkHttpClient,
    ) : ApiModelCatalogPort {
        override suspend fun fetchModels(
            provider: ApiProvider,
            credential: String,
            baseUrl: String?,
        ): ApiModelCatalogResult {
            if (!ApiProviderModelPolicy.supportsModelDiscovery(provider)) {
                throw ApiModelCatalogException(
                    errorCode = ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER,
                    message = "Model discovery is not supported for provider $provider.",
                )
            }
            val models =
                if (provider == ApiProvider.FAL) {
                    discoverFal(credential = credential, modelId = null)
                } else {
                    discover(provider, credential)
                }
            return ApiModelCatalogResult(
                models
                    .mapNotNull { it.applyCatalogCapabilities(provider) }
                    .distinctBy(DiscoveredApiModel::id)
                    .sortedBy(DiscoveredApiModel::id),
            )
        }

        override suspend fun fetchModel(
            provider: ApiProvider,
            credential: String,
            modelId: String,
            baseUrl: String?,
        ): DiscoveredApiModel? {
            val trimmedId = modelId.trim()
            if (provider == ApiProvider.FAL) {
                return discoverFal(credential = credential, modelId = trimmedId)
                    .firstOrNull { it.id == trimmedId }
                    ?.applyCatalogCapabilities(ApiProvider.FAL)
            }
            return fetchModels(provider = provider, credential = credential, baseUrl = baseUrl)
                .models
                .firstOrNull { it.id == trimmedId }
        }

        override suspend fun fetchFalCatalogPage(
            credential: String,
            category: String?,
            query: String?,
            status: String,
        ): ApiModelCatalogResult {
            val models =
                discoverFal(
                    credential = credential,
                    modelId = null,
                    category = category,
                    query = query,
                    status = status,
                )
            return ApiModelCatalogResult(
                models
                    .mapNotNull { it.applyCatalogCapabilities(ApiProvider.FAL) }
                    .distinctBy(DiscoveredApiModel::id),
            )
        }

        private suspend fun discoverFal(
            credential: String,
            modelId: String?,
            category: String? = null,
            query: String? = null,
            status: String = "active",
        ): List<DiscoveredApiModel> {
            val token = requiredToken()
            val endpoint =
                requiredEndpoint(
                    functionName = PROVIDED_FAL_MODEL_CATALOG_FUNCTION,
                    message = "fal model catalog endpoint is not configured.",
                )
            val vaultCredentialId = ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credential)
            val page =
                postAndExtractPage(
                    endpoint = endpoint,
                    token = token,
                    body =
                        falCatalogBody(
                            vaultCredentialId = vaultCredentialId,
                            credential = credential,
                            modelId = modelId,
                            category = category,
                            query = query,
                            status = status,
                        ),
                    failureLabel = "fal model catalog failed",
                    malformedMessage = "Malformed fal model catalog response.",
                ) ?: return emptyList()
            return parseFalCatalogModels(page.first)
        }

        private suspend fun requiredToken(): String =
            acquireToken(tokenPort)
                ?.takeIf { it.isNotBlank() }
                ?: throw ApiModelCatalogException(
                    errorCode = ApiModelCatalogErrorCode.UNAUTHENTICATED,
                    message = "Model discovery runs through Enclave functions and requires sign-in.",
                )

        private fun requiredEndpoint(
            functionName: String,
            message: String,
        ): String {
            val raw = endpointsPort.url(functionName)?.takeIf { it.isNotBlank() }
            val validated = raw?.toHttpUrlOrNull()?.toString()
            return validated
                ?: throw ApiModelCatalogException(
                    errorCode = ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED,
                    message = message,
                )
        }

        private fun serverProviderId(provider: ApiProvider): String =
            provider.byokVaultProviderId
                ?: throw ApiModelCatalogException(
                    errorCode = ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER,
                    message = "Model discovery is not supported for provider $provider.",
                )

        private suspend fun discover(
            provider: ApiProvider,
            credential: String,
        ): List<DiscoveredApiModel> {
            val token = requiredToken()
            val endpoint =
                requiredEndpoint(
                    functionName = BYOK_MODEL_DISCOVERY_FUNCTION,
                    message = "Model discovery endpoint is not configured.",
                )
            val serverProviderId = serverProviderId(provider)
            val vaultCredentialId = ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credential)
            val body =
                buildJsonObject {
                    put("provider", serverProviderId)
                    if (vaultCredentialId != null) {
                        put("credentialId", vaultCredentialId)
                    } else {
                        put("apiKey", credential)
                    }
                }
            val rows =
                postAndExtractPage(
                    endpoint = endpoint,
                    token = token,
                    body = body,
                    failureLabel = "Model discovery failed",
                    malformedMessage = "Malformed model discovery response.",
                )?.first ?: return emptyList()
            return parseModels(rows)
        }

        private suspend fun postJsonOrThrow(
            endpoint: String,
            token: String,
            body: JsonObject,
            failureLabel: String,
        ): String {
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $token")
                    .header("Content-Type", "application/json")
                    .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()
            val (statusCode, text, retryAfterMs) = executeTextWithRetryAfterOrThrow(request)
            if (statusCode !in SUCCESS_RANGE) {
                val info = ProvidedHttpSupport.parseErrorInfo(statusCode, text, TAG, retryAfterMs = retryAfterMs)
                val displayCode = info.code.ifBlank { "http_$statusCode" }
                throw ApiModelCatalogException(
                    errorCode = classifyUpstreamError(serverCode = info.code, httpStatus = statusCode),
                    message = "$failureLabel ($displayCode): ${info.message.ifBlank { "request failed with HTTP $statusCode" }}",
                    retryAfterMs = info.retryAfterMs,
                )
            }
            return text
        }

        /** One catalog page: the models array plus the full response object (pagination fields live beside `models`). */
        private suspend fun postAndExtractPage(
            endpoint: String,
            token: String,
            body: JsonObject,
            failureLabel: String,
            malformedMessage: String,
        ): Pair<JsonArray, JsonObject>? {
            val text =
                postJsonOrThrow(
                    endpoint = endpoint,
                    token = token,
                    body = body,
                    failureLabel = failureLabel,
                )
            val root = parseRootObjectOrThrow(text, malformedMessage)
            val modelsElement = root["models"] ?: return null
            val rows =
                modelsElement as? JsonArray
                    ?: throw ApiModelCatalogException(
                        errorCode = ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                        message = malformedMessage,
                    )
            return rows to root
        }

        private suspend fun executeTextWithRetryAfterOrThrow(request: Request): Triple<Int, String, Long?> =
            try {
                val response = ProvidedHttpSupport.executeCall(okHttpClient.newCall(request))
                withContext(Dispatchers.IO) {
                    response.use { resp ->
                        Triple(
                            resp.code,
                            resp.body.string(),
                            parseRetryAfterMs(resp.header("Retry-After")),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                throw ApiModelCatalogException(
                    errorCode = ApiModelCatalogErrorCode.NETWORK_ERROR,
                    message = "Model discovery request failed: ${e.message}",
                    cause = e,
                )
            }

        private companion object {
            const val TAG = "ApiModelCatalog"
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
            val SUCCESS_RANGE = 200..299
        }
    }

private suspend fun acquireToken(tokenPort: ProvidedInferenceTokenPort): String? =
    try {
        tokenPort.idToken()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw ApiModelCatalogException(
            errorCode = ApiModelCatalogErrorCode.NETWORK_ERROR,
            message = "Failed to acquire auth token for model discovery: ${e.message}",
            cause = e,
        )
    } catch (e: Exception) {
        throw ApiModelCatalogException(
            errorCode = classifyTokenFailure(e),
            message = "Failed to acquire auth token for model discovery: ${e.message}",
            cause = e,
        )
    }

private fun classifyTokenFailure(error: Throwable): ApiModelCatalogErrorCode {
    var current: Class<*>? = error.javaClass
    while (current != null) {
        when (current.name) {
            "com.google.firebase.FirebaseNetworkException" -> return ApiModelCatalogErrorCode.NETWORK_ERROR
            "com.google.firebase.auth.FirebaseAuthException" -> return ApiModelCatalogErrorCode.UNAUTHENTICATED
        }
        current = current.superclass
    }
    return ApiModelCatalogErrorCode.UPSTREAM_ERROR
}

private fun parseRootObjectOrThrow(
    text: String,
    malformedMessage: String,
): JsonObject =
    try {
        Json.parseToJsonElement(text) as? JsonObject
            ?: throw ApiModelCatalogException(
                errorCode = ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                message = malformedMessage,
            )
    } catch (e: SerializationException) {
        throw ApiModelCatalogException(
            errorCode = ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
            message = malformedMessage,
            cause = e,
        )
    } catch (e: IllegalArgumentException) {
        throw ApiModelCatalogException(
            errorCode = ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
            message = malformedMessage,
            cause = e,
        )
    }

private fun classifyUpstreamError(
    serverCode: String,
    httpStatus: Int,
): ApiModelCatalogErrorCode {
    when (ProvidedHttpErrorKind.fromCode(serverCode)) {
        ProvidedHttpErrorKind.UNAUTHENTICATED -> return ApiModelCatalogErrorCode.UNAUTHENTICATED
        ProvidedHttpErrorKind.ENTITLEMENT_REQUIRED -> return ApiModelCatalogErrorCode.NOT_ENTITLED
        ProvidedHttpErrorKind.RATE_LIMITED -> return ApiModelCatalogErrorCode.RATE_LIMITED
        ProvidedHttpErrorKind.ALLOWANCE_EXHAUSTED,
        ProvidedHttpErrorKind.KEY_NOT_PROVISIONED,
        ProvidedHttpErrorKind.UPSTREAM,
        null,
        -> Unit
    }
    return when (serverCode) {
        "catalog_not_configured" -> ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED
        "credential_not_found", "byok_key_rejected" -> ApiModelCatalogErrorCode.INVALID_CREDENTIAL
        else ->
            // Explicit non-gate codes (e.g. `upstream_error`) never promote 401/429 to auth or rate-limit.
            if (serverCode.isNotBlank()) {
                classifyByStatusClass(httpStatus)
            } else {
                classifyBlankCodeStatus(httpStatus)
            }
    }
}

private fun classifyByStatusClass(httpStatus: Int): ApiModelCatalogErrorCode =
    when (httpStatus) {
        in HTTP_CLIENT_ERROR_RANGE -> ApiModelCatalogErrorCode.UPSTREAM_CLIENT_ERROR
        in HTTP_SERVER_ERROR_RANGE -> ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR
        else -> ApiModelCatalogErrorCode.UPSTREAM_ERROR
    }

private fun classifyBlankCodeStatus(httpStatus: Int): ApiModelCatalogErrorCode =
    when (httpStatus) {
        HTTP_UNAUTHORIZED -> ApiModelCatalogErrorCode.UNAUTHENTICATED
        HTTP_TOO_MANY_REQUESTS -> ApiModelCatalogErrorCode.RATE_LIMITED
        else -> classifyByStatusClass(httpStatus)
    }

private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_TOO_MANY_REQUESTS = 429
private val HTTP_CLIENT_ERROR_RANGE = 400..499
private val HTTP_SERVER_ERROR_RANGE = 500..599

private fun parseModels(rows: JsonArray): List<DiscoveredApiModel> =
    rows.mapNotNull { element ->
        val row = element as? JsonObject ?: return@mapNotNull null
        val id = (row["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        DiscoveredApiModel(
            id = id,
            name = (row["name"] as? JsonPrimitive)?.contentOrNull,
            contextWindowTokens = (row["contextWindowTokens"] as? JsonPrimitive)?.intOrNull,
            maxOutputTokens = (row["maxOutputTokens"] as? JsonPrimitive)?.intOrNull,
            promptPrice = (row["promptUsdPerMillion"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull(),
            completionPrice = (row["completionUsdPerMillion"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull(),
            isMultimodal = (row["isMultimodal"] as? JsonPrimitive)?.booleanOrNull,
        )
    }

private fun falCatalogBody(
    vaultCredentialId: String?,
    credential: String,
    modelId: String?,
    category: String? = null,
    query: String? = null,
    status: String = "active",
): JsonObject =
    buildJsonObject {
        when {
            vaultCredentialId != null -> put("credentialId", vaultCredentialId)
            credential.isNotBlank() -> put("apiKey", credential)
        }
        modelId?.takeIf { it.isNotBlank() }?.let { put("modelId", it) }
        if (modelId.isNullOrBlank()) {
            category?.takeIf { it.isNotBlank() }?.let { put("category", it) }
            query?.takeIf { it.isNotBlank() }?.let { put("query", it) }
            put("status", status)
        }
    }
