package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.StaticApiModelCatalog
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Static API model catalog (ENC-1168): serves the single domain-layer
 * [StaticApiModelCatalog] instead of fetching provider `/models`
 * endpoints directly. The proxy-everything end-state forbids direct
 * provider calls from the client; dynamic fields (live pricing,
 * context windows, endpoint routing) are a named gap until a server
 * catalog function exists. The [ApiModelCatalogPort] shape and its
 * callers are unchanged.
 */
@Singleton
class ApiModelCatalogRepositoryImpl
    @Inject
    constructor() : ApiModelCatalogPort {
        override suspend fun fetchModels(
            provider: ApiProvider,
            apiKey: String,
            baseUrl: String?,
        ): ApiModelCatalogResult {
            require(ApiProviderModelPolicy.supportsModelDiscovery(provider)) {
                "Model discovery is not supported for provider $provider."
            }
            return ApiModelCatalogResult(staticModels(provider))
        }

        override suspend fun fetchModel(
            provider: ApiProvider,
            apiKey: String,
            modelId: String,
            baseUrl: String?,
        ): DiscoveredApiModel? =
            staticModels(provider).firstOrNull { it.id == modelId.trim() }

        private fun staticModels(provider: ApiProvider): List<DiscoveredApiModel> =
            StaticApiModelCatalog.modelsFor(provider)
                .mapNotNull { it.applyCatalogCapabilities(provider) }
                .distinctBy(DiscoveredApiModel::id)
                .sortedBy(DiscoveredApiModel::id)
    }
