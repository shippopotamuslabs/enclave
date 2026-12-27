package com.browntowndev.enclave.application.usecase.byok

import javax.inject.Inject
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.resolveCatalogCredential
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

interface FetchApiProviderModelDetailUseCase {
    suspend operator fun invoke(
        provider: ApiProvider,
        modelId: String,
        currentApiKey: String,
        credentialAlias: String? = null,
        baseUrl: String? = null,
    ): DiscoveredApiModel?
}

class FetchApiProviderModelDetailUseCaseImpl
    @Inject
    constructor(
        private val apiModelCatalog: ApiModelCatalogPort,
    ) : FetchApiProviderModelDetailUseCase {
        override suspend fun invoke(
            provider: ApiProvider,
            modelId: String,
            currentApiKey: String,
            credentialAlias: String?,
            baseUrl: String?,
        ): DiscoveredApiModel? {
            val credential =
                resolveCatalogCredential(
                    currentApiKey = currentApiKey,
                    credentialAlias = credentialAlias,
                )
            require(provider == ApiProvider.FAL || credential.isNotBlank()) {
                "An API key is required to fetch provider model details."
            }
            return apiModelCatalog.fetchModel(
                provider = provider,
                credential = credential,
                modelId = modelId,
                baseUrl = baseUrl,
            )
        }
    }
