package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.application.port.inference.BYOK_MODEL_DISCOVERY_FUNCTION
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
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
 * Live BYOK model discovery through the Enclave proxy (ENC-1035):
 * POSTs `{provider, credentialId|apiKey}` to the `byokModelDiscovery`
 * function with the signed-in user's ID token; the server alone
 * chooses the key branch (vault unwrap vs just-typed key), calls the
 * provider's live models endpoint, and returns the normalized list.
 * The client never calls a provider API and never consults the
 * Provided catalog here. fal stays discovery-empty (manual model-ID
 * entry, ENC-950): no server models path exists for it.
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
            if (provider == ApiProvider.FAL) {
                return ApiModelCatalogResult(emptyList())
            }
            val models = discover(provider, credential)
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
        ): DiscoveredApiModel? =
            fetchModels(provider = provider, credential = credential, baseUrl = baseUrl)
                .models
                .firstOrNull { it.id == modelId.trim() }

        private suspend fun requiredToken(): String =
            tokenPort.idToken()?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException(
                    "Model discovery runs through Enclave functions and requires sign-in.",
                )

        private fun requiredEndpoint(): String =
            endpointsPort.url(BYOK_MODEL_DISCOVERY_FUNCTION)?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Model discovery endpoint is not configured.")

        private fun serverProviderId(provider: ApiProvider): String =
            provider.byokVaultProviderId
                ?: throw IllegalStateException("Model discovery is not supported for provider $provider.")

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
                throw IllegalStateException(
                    "Model discovery failed (${info.code.ifBlank { "http_$statusCode" }}): " +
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
                throw IllegalStateException("Model discovery request failed: ${e.message}", e)
            }

        private fun parseModels(text: String): List<DiscoveredApiModel> {
            val root =
                runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
                    ?: throw IllegalStateException("Malformed model discovery response.")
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
