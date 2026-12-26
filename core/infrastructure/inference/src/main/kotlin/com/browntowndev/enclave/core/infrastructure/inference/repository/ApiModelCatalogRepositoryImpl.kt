package com.browntowndev.enclave.core.infrastructure.inference.repository

import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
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
import com.browntowndev.enclave.core.infrastructure.inference.ProvidedHttpSupport
import com.browntowndev.enclave.core.logging.LoggingPort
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
        private val loggingPort: LoggingPort,
        private val okHttpClient: OkHttpClient,
    ) : ApiModelCatalogPort {
        override suspend fun fetchModels(
            provider: ApiProvider,
            credential: String,
            baseUrl: String?,
        ): ApiModelCatalogResult {
            if (!ApiProviderModelPolicy.supportsModelDiscovery(provider)) {
                throw ApiModelCatalogException(
                    code = ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER.wireCode,
                    message = "Model discovery is not supported for provider $provider.",
                    errorCode = ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER,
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

        private suspend fun discoverFal(
            credential: String,
            modelId: String?,
        ): List<DiscoveredApiModel> {
            val token = requiredToken()
            val endpoint =
                requiredEndpoint(
                    functionName = PROVIDED_FAL_MODEL_CATALOG_FUNCTION,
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
            val text = postJsonOrThrow(endpoint, token, body, failureLabel = "fal model catalog failed")
            val root =
                ProvidedHttpSupport.parseObject(text, loggingPort, TAG)
                    ?: throw ApiModelCatalogException(
                        code = ApiModelCatalogErrorCode.MALFORMED_RESPONSE.wireCode,
                        message = "Malformed fal model catalog response.",
                        errorCode = ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                    )
            return parseFalCatalogModels(root)
        }

        private suspend fun requiredToken(): String =
            tokenPort.idToken()?.takeIf { it.isNotBlank() }
                ?: throw ApiModelCatalogException(
                    code = ApiModelCatalogErrorCode.UNAUTHENTICATED.wireCode,
                    message = "Model discovery runs through Enclave functions and requires sign-in.",
                    errorCode = ApiModelCatalogErrorCode.UNAUTHENTICATED,
                )

        private fun requiredEndpoint(
            functionName: String,
            message: String,
        ): String =
            endpointsPort.url(functionName)?.takeIf { it.isNotBlank() }
                ?: throw ApiModelCatalogException(
                    code = ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED.wireCode,
                    message = message,
                    errorCode = ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED,
                )

        private fun serverProviderId(provider: ApiProvider): String =
            provider.byokVaultProviderId
                ?: throw ApiModelCatalogException(
                    code = ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER.wireCode,
                    message = "Model discovery is not supported for provider $provider.",
                    errorCode = ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER,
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
            val text = postJsonOrThrow(endpoint, token, body, failureLabel = "Model discovery failed")
            val root =
                ProvidedHttpSupport.parseObject(text, loggingPort, TAG)
                    ?: throw ApiModelCatalogException(
                        code = ApiModelCatalogErrorCode.MALFORMED_RESPONSE.wireCode,
                        message = "Malformed model discovery response.",
                        errorCode = ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                    )
            return parseModels(root)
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
            val (statusCode, text) = executeTextOrThrow(request)
            if (statusCode !in SUCCESS_RANGE) {
                val info = ProvidedHttpSupport.parseErrorInfo(statusCode, text, loggingPort, TAG)
                val code = info.code.ifBlank { "http_$statusCode" }
                throw ApiModelCatalogException(
                    code = code,
                    message = "$failureLabel ($code): ${info.message.ifBlank { "request failed with HTTP $statusCode" }}",
                    errorCode = ApiModelCatalogErrorCode.UPSTREAM_ERROR,
                    httpStatus = statusCode,
                )
            }
            return text
        }

        private suspend fun executeTextOrThrow(request: Request): Pair<Int, String> =
            try {
                ProvidedHttpSupport.executeText(okHttpClient, request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                throw ApiModelCatalogException(
                    code = ApiModelCatalogErrorCode.NETWORK_ERROR.wireCode,
                    message = "Model discovery request failed: ${e.message}",
                    errorCode = ApiModelCatalogErrorCode.NETWORK_ERROR,
                    cause = e,
                )
            }

        private fun parseModels(root: JsonObject): List<DiscoveredApiModel> {
            val modelsElement = root["models"] ?: return emptyList()
            val rows =
                modelsElement as? JsonArray
                    ?: throw ApiModelCatalogException(
                        code = ApiModelCatalogErrorCode.MALFORMED_RESPONSE.wireCode,
                        message = "Malformed model discovery response.",
                        errorCode = ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                    )
            return rows.mapNotNull { element ->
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
        }

        private companion object {
            const val TAG = "ApiModelCatalog"
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
            val SUCCESS_RANGE = 200..299
        }
    }
