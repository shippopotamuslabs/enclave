package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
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
 * Single owner for model-catalog credential resolution (ENC-1160):
 * a just-typed key wins verbatim for pre-enrollment (mirroring
 * `byokModelDiscovery`); a vaulted alias resolves to the marker itself
 * (the server unwraps the vaulted key). Legacy non-vault aliases never
 * read the on-device key store and resolve to blank so media catalogs
 * fall through to the server secret and BYOK discovery requires a
 * vaulted or just-typed key.
 */
fun resolveCatalogCredential(
    currentApiKey: String,
    credentialAlias: String?,
): String =
    when {
        currentApiKey.isNotBlank() -> currentApiKey
        credentialAlias != null &&
            ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credentialAlias) != null ->
            credentialAlias
        else -> ""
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
            require(credential.isNotBlank()) {
                "An API key is required to fetch provider models."
            }
            return apiModelCatalog.fetchModels(provider, credential, baseUrl)
        }
    }
