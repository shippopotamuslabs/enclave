package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.application.port.repository.resolveCatalogCredential
import javax.inject.Inject

interface FetchApiProviderModelsUseCase {
    suspend operator fun invoke(
        provider: ApiProvider,
        currentApiKey: String,
        credentialAlias: String? = null,
        baseUrl: String? = null,
    ): ApiModelCatalogResult
}

class FetchApiProviderModelsUseCaseImpl
    @Inject
    constructor(
        private val apiModelCatalog: ApiModelCatalogPort,
    ) : FetchApiProviderModelsUseCase {
        override suspend fun invoke(
            provider: ApiProvider,
            currentApiKey: String,
            credentialAlias: String?,
            baseUrl: String?,
        ): ApiModelCatalogResult {
            val credential =
                resolveCatalogCredential(
                    currentApiKey = currentApiKey,
                    credentialAlias = credentialAlias,
                )
            require(provider == ApiProvider.FAL || credential.isNotBlank()) {
                "An API key is required to fetch provider models."
            }
            return apiModelCatalog.fetchModels(provider, credential, baseUrl)
        }
    }
