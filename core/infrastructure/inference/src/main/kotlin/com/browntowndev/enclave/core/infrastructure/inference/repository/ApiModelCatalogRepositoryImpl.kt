package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.application.port.inference.BYOK_MODEL_DISCOVERY_FUNCTION
import com.browntowndev.enclave.application.port.inference.PROVIDED_FAL_MODEL_CATALOG_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpSupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.byokVaultProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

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
        private val loggingPort: LoggingPort,
        private val okHttpClient: OkHttpClient,
    ) : ApiModelCatalogPort {
        override suspend fun fetchModels(
            provider: ApiProvider,
            credential: String,
            baseUrl: String?,
        ): ApiModelCatalogResult {
            require(ApiProviderModelPolicy.supportsModelDiscovery(provider)) {
                "Model discovery is not supported for provider $provider."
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

        private suspend fun discoverFal(
            credential: String,
            modelId: String?,
        ): List<DiscoveredApiModel> {
            val token = requiredToken()
            val endpoint =
                endpointsPort.url(PROVIDED_FAL_MODEL_CATALOG_FUNCTION)?.takeIf { it.isNotBlank() }
                    ?: throw ApiModelCatalogException(
                        code = "catalog_not_configured",
                        message = "fal model catalog endpoint is not configured.",
                    )
            val vaultCredentialId = ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credential)
            val body =
                buildJsonObject {
                    when {
                        vaultCredentialId != null -> put("credentialId", vaultCredentialId)
                        credential.isNotBlank() -> put("apiKey", credential)
                    }
                    modelId?.takeIf { it.isNotBlank() }?.let { put("modelId", it) }
                }
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $token")
                    .header("Content-Type", "application/json")
                    .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()
            val (statusCode, text) = executeTextOrThrow(request)
            if (statusCode !in SUCCESS_RANGE) {
                val info = ProvidedHttpSupport.parseErrorInfo(statusCode, text, loggingPort, TAG)
                val code = info.code.ifBlank { "http_$statusCode" }
                throw ApiModelCatalogException(
                    code = code,
                    message =
                        "fal model catalog failed ($code): " +
                            (info.message.ifBlank { "request failed with HTTP $statusCode" }),
                )
            }
            return parseFalCatalogModels(text)
        }

        private suspend fun requiredToken(): String =
            tokenPort.idToken()?.takeIf { it.isNotBlank() }
                ?: throw ApiModelCatalogException(
                    code = "unauthenticated",
                    message = "Model discovery runs through Enclave functions and requires sign-in.",
                )

        private fun requiredEndpoint(): String =
            endpointsPort.url(BYOK_MODEL_DISCOVERY_FUNCTION)?.takeIf { it.isNotBlank() }
                ?: throw ApiModelCatalogException(
                    code = "catalog_not_configured",
                    message = "Model discovery endpoint is not configured.",
                )

        private fun serverProviderId(provider: ApiProvider): String =
            provider.byokVaultProviderId
                ?: throw ApiModelCatalogException(
                    code = "unsupported_provider",
                    message = "Model discovery is not supported for provider $provider.",
                )

        private suspend fun discover(
            provider: ApiProvider,
            credential: String,
        ): List<DiscoveredApiModel> {
            val token = requiredToken()
            val endpoint = requiredEndpoint()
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
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $token")
                    .header("Content-Type", "application/json")
                    .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()
            val (statusCode, text) = executeTextOrThrow(request)
            if (statusCode !in SUCCESS_RANGE) {
                val info = ProvidedHttpSupport.parseErrorInfo(statusCode, text, loggingPort, TAG)
                val code = info.code.ifBlank { "http_$statusCode" }
                throw ApiModelCatalogException(
                    code = code,
                    message =
                        "Model discovery failed ($code): " +
                            (info.message.ifBlank { "request failed with HTTP $statusCode" }),
                )
            }
            return parseModels(text)
        }

        private suspend fun executeTextOrThrow(request: Request): Pair<Int, String> =
            try {
                ProvidedHttpSupport.executeText(okHttpClient, request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                loggingPort.warning(TAG, "Model discovery request failed error=${e.message}")
                throw ApiModelCatalogException(
                    code = "network_error",
                    message = "Model discovery request failed: ${e.message}",
                    cause = e,
                )
            }

        private fun parseModels(text: String): List<DiscoveredApiModel> {
            val root =
                runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
                    ?: throw ApiModelCatalogException(
                        code = "malformed_response",
                        message = "Malformed model discovery response.",
                    )
            val rows = root["models"]?.jsonArray ?: return emptyList()
            return rows.mapNotNull { element ->
                val row = element as? JsonObject ?: return@mapNotNull null
                val id = row["id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                DiscoveredApiModel(
                    id = id,
                    name = row["name"]?.jsonPrimitive?.content,
                    contextWindowTokens = row["contextWindowTokens"]?.jsonPrimitive?.intOrNull,
                    maxOutputTokens = row["maxOutputTokens"]?.jsonPrimitive?.intOrNull,
                    promptPrice = row["promptUsdPerMillion"]?.jsonPrimitive?.content?.toDoubleOrNull(),
                    completionPrice = row["completionUsdPerMillion"]?.jsonPrimitive?.content?.toDoubleOrNull(),
                    isMultimodal = row["isMultimodal"]?.jsonPrimitive?.booleanOrNull,
                )
            }
        }

        private companion object {
            const val TAG = "ApiModelCatalog"
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
            val SUCCESS_RANGE = 200..299
        }
    }
