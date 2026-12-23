package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.OpenRouterModelEndpoint
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.core.infrastructure.inference.google.GoogleGenAiClientProvider
import com.browntowndev.enclave.core.infrastructure.inference.OpenAiClientProviderPort
import com.google.genai.types.Model
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ApiModelCatalogRepositoryImpl
    @Inject
    constructor(
        private val openAiClientProvider: OpenAiClientProviderPort,
        private val googleGenAiClientProvider: GoogleGenAiClientProvider,
        private val httpClient: Call.Factory,
        private val loggingPort: LoggingPort,
    ) : ApiModelCatalogPort {
        override suspend fun fetchModels(
            provider: ApiProvider,
            apiKey: String,
            baseUrl: String?,
        ): ApiModelCatalogResult =
            withContext(Dispatchers.IO) {
                require(ApiProviderModelPolicy.supportsModelDiscovery(provider)) {
                    "Model discovery is not supported for provider $provider."
                }
                val resolvedBaseUrl = baseUrl?.takeIf { it.isNotBlank() } ?: provider.defaultBaseUrl()

                fetchModelsByProvider(
                    provider = provider,
                    apiKey = apiKey,
                    resolvedBaseUrl = resolvedBaseUrl,
                )
            }

        private suspend fun fetchModelsByProvider(
            provider: ApiProvider,
            apiKey: String,
            resolvedBaseUrl: String?,
        ): ApiModelCatalogResult =
            when (provider) {
                ApiProvider.ANTHROPIC ->
                    ApiModelCatalogResult(
                        AnthropicModelCatalogSupport.fetchModels(
                            httpClient = httpClient,
                            apiKey = apiKey,
                            baseUrl = resolvedBaseUrl,
                        ),
                    )

                ApiProvider.GOOGLE -> fetchGoogleModels(apiKey = apiKey, resolvedBaseUrl = resolvedBaseUrl)

                ApiProvider.OPENROUTER ->
                    ApiModelCatalogResult(
                        OpenRouterModelCatalogSupport.fetchModels(
                            httpClient = httpClient,
                            apiKey = apiKey,
                            baseUrl = checkNotNull(resolvedBaseUrl),
                        ),
                    )

                ApiProvider.XAI ->
                    ApiModelCatalogResult(
                        XaiModelCatalogSupport.fetchModels(
                            httpClient = httpClient,
                            apiKey = apiKey,
                            baseUrl = checkNotNull(resolvedBaseUrl),
                            loggingPort = loggingPort,
                        ),
                    )

                ApiProvider.FAL -> fetchFalModels(apiKey = apiKey, resolvedBaseUrl = resolvedBaseUrl)

                ApiProvider.DEEPSEEK, ApiProvider.ZAI ->
                    ApiModelCatalogResult(
                        OpenAiCompatibleModelCatalogSupport.fetchModels(
                            httpClient = httpClient,
                            apiKey = apiKey,
                            baseUrl = checkNotNull(resolvedBaseUrl),
                            provider = provider,
                        ),
                    )

                else -> fetchOpenAiModels(provider = provider, apiKey = apiKey, resolvedBaseUrl = resolvedBaseUrl)
            }

        private suspend fun fetchGoogleModels(
            apiKey: String,
            resolvedBaseUrl: String?,
        ): ApiModelCatalogResult =
            ApiModelCatalogResult(
                googleGenAiClientProvider
                    .listModels(apiKey = apiKey, baseUrl = resolvedBaseUrl)
                    .asSequence()
                    .mapNotNull { toGoogleDiscoveredModel(it) }
                    .filter { it.id.isNotBlank() }
                    .distinctBy(DiscoveredApiModel::id)
                    .sortedBy(DiscoveredApiModel::id)
                    .toList(),
            )

        private suspend fun fetchFalModels(
            apiKey: String,
            resolvedBaseUrl: String?,
        ): ApiModelCatalogResult {
            val (models, isTruncated) =
                FalModelCatalogSupport.fetchModels(
                    httpClient = httpClient,
                    apiKey = apiKey,
                    baseUrl = resolvedBaseUrl,
                    loggingPort = loggingPort,
                )
            return ApiModelCatalogResult(models = models, isTruncated = isTruncated)
        }

        private suspend fun fetchOpenAiModels(
            provider: ApiProvider,
            apiKey: String,
            resolvedBaseUrl: String?,
        ): ApiModelCatalogResult =
            ApiModelCatalogResult(
                openAiClientProvider
                    .getClient(apiKey = apiKey, baseUrl = resolvedBaseUrl)
                    .models()
                    .list()
                    .dataOrThrow()
                    .mapNotNull {
                        DiscoveredApiModel(
                            id = it.idOrThrow(),
                            created = it.createdOrThrow(),
                        ).applyCatalogCapabilities(provider)
                    }.distinctBy(DiscoveredApiModel::id)
                    .sortedBy(DiscoveredApiModel::id),
            )

        override suspend fun fetchModel(
            provider: ApiProvider,
            apiKey: String,
            modelId: String,
            baseUrl: String?,
        ): DiscoveredApiModel? =
            withContext(Dispatchers.IO) {
                val resolvedBaseUrl = baseUrl?.takeIf { it.isNotBlank() } ?: provider.defaultBaseUrl()
                when (provider) {
                    ApiProvider.FAL ->
                        FalModelCatalogSupport.fetchModelDetail(
                            httpClient = httpClient,
                            apiKey = apiKey,
                            modelId = modelId,
                            baseUrl = resolvedBaseUrl,
                        )

                    ApiProvider.XAI ->
                        XaiModelCatalogSupport
                            .fetchModelDetail(
                                httpClient = httpClient,
                                apiKey = apiKey,
                                baseUrl = checkNotNull(resolvedBaseUrl),
                                loggingPort = loggingPort,
                                modelId = modelId,
                            )?.applyCatalogCapabilities(provider)

                    else -> null
                }
            }

        override suspend fun fetchModelEndpoints(
            modelId: String,
            apiKey: String,
            baseUrl: String?,
        ): List<OpenRouterModelEndpoint> =
            withContext(Dispatchers.IO) {
                val resolvedBaseUrl =
                    baseUrl?.takeIf { it.isNotBlank() } ?: "https://openrouter.ai/api/v1"
                OpenRouterModelCatalogSupport.fetchModelEndpoints(
                    httpClient = httpClient,
                    apiKey = apiKey,
                    baseUrl = resolvedBaseUrl,
                    modelId = modelId,
                )
            }

        internal fun parseOpenRouterModelEndpoints(responseBody: String): List<OpenRouterModelEndpoint> =
            OpenRouterModelCatalogSupport.parseModelEndpoints(responseBody)

        private fun toGoogleDiscoveredModel(model: Model): DiscoveredApiModel? =
            DiscoveredApiModel(
                id = normalizeGoogleModelName(model),
                contextWindowTokens = model.inputTokenLimit().orElse(null),
                maxOutputTokens = model.outputTokenLimit().orElse(null),
            ).applyCatalogCapabilities(
                provider = ApiProvider.GOOGLE,
                supportedGenerationMethods = model.supportedActions().orElse(emptyList()),
            )

        private fun normalizeGoogleModelName(model: Model): String =
            model
                .name()
                .orElse("")
                .removePrefix("models/")
                .removePrefix("publishers/google/models/")
                .substringAfterLast('/')

        internal fun parseAnthropicModels(responseBody: String): List<DiscoveredApiModel> =
            AnthropicModelCatalogSupport.parseModels(responseBody)

        internal fun parseOpenRouterModels(responseBody: String): List<DiscoveredApiModel> =
            OpenRouterModelCatalogSupport.parseModels(responseBody)

        internal fun parseOpenAiCompatibleModels(
            responseBody: String,
            provider: ApiProvider,
        ): List<DiscoveredApiModel> = OpenAiCompatibleModelCatalogSupport.parseModels(responseBody, provider)

        internal fun parseFalModels(responseBody: String): List<DiscoveredApiModel> =
            FalModelCatalogSupport.parseModels(responseBody)

        internal fun parseXaiModels(
            responseBody: String,
            isChat: Boolean = false,
            isImageGen: Boolean = false,
            isVideoGen: Boolean = false,
        ): List<DiscoveredApiModel> =
            XaiModelCatalogSupport.parseModels(
                responseBody = responseBody,
                isChat = isChat,
                isImageGen = isImageGen,
                isVideoGen = isVideoGen,
            )

        internal fun parseXaiModelDetail(
            responseBody: String,
            requestedModelId: String,
            isChat: Boolean = false,
            isImageGen: Boolean = false,
            isVideoGen: Boolean = false,
        ): DiscoveredApiModel? =
            XaiModelCatalogSupport.parseModelDetail(
                responseBody = responseBody,
                requestedModelId = requestedModelId,
                isChat = isChat,
                isImageGen = isImageGen,
                isVideoGen = isVideoGen,
            )
    }
