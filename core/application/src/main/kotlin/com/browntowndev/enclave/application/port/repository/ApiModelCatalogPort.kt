package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

data class ApiModelCatalogResult(
    val models: List<DiscoveredApiModel>,
    val isTruncated: Boolean = false,
)

/**
 * Live BYOK model discovery (ENC-1035): [credential] is either a just-typed
 * key, a vault marker alias (`vaulted:<credentialId>`), or blank when a
 * server-held secret serves the catalog.
 */
interface ApiModelCatalogPort {
    suspend fun fetchModels(
        provider: ApiProvider,
        credential: String,
        baseUrl: String? = null,
    ): ApiModelCatalogResult

    suspend fun fetchModel(
        provider: ApiProvider,
        credential: String,
        modelId: String,
        baseUrl: String? = null,
    ): DiscoveredApiModel?
}

/** Returns a just-typed key, a vaulted credential marker, or blank for non-vault aliases. */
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
