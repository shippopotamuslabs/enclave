package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import javax.inject.Inject

interface FetchApiProviderModelsUseCase {
    suspend operator fun invoke(
        provider: ApiProvider,
        currentApiKey: String,
        credentialAlias: String? = null,
        baseUrl: String? = null,
    ): ApiModelCatalogResult
}

/**
 * Resolves the discovery credential for [ApiModelCatalogPort] (ENC-1035):
 * a just-typed key wins verbatim; a vaulted alias resolves to the
 * marker itself (the server unwraps the vaulted key — vaulted rows
 * hold no device key to look up); any other alias falls back to the
 * device-stored key. Blank result means no credential is available.
 */
internal suspend fun resolveCatalogCredential(
    currentApiKey: String,
    credentialAlias: String?,
    apiKeyProvider: ApiKeyProviderPort,
): String =
    when {
        currentApiKey.isNotBlank() -> currentApiKey
        credentialAlias != null &&
            ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credentialAlias) != null ->
            credentialAlias
        else ->
            credentialAlias
                ?.takeIf { it.isNotBlank() }
                ?.let { apiKeyProvider.getApiKey(it) }
                .orEmpty()
    }

class FetchApiProviderModelsUseCaseImpl
    @Inject
    constructor(
        private val apiModelCatalog: ApiModelCatalogPort,
        private val apiKeyProvider: ApiKeyProviderPort,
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
                    apiKeyProvider = apiKeyProvider,
                )
            require(credential.isNotBlank()) {
                "An API key is required to fetch provider models."
            }
            return apiModelCatalog.fetchModels(provider, credential, baseUrl)
        }
    }
