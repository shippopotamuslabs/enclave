package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

data class ApiModelCatalogResult(
    val models: List<DiscoveredApiModel>,
    val isTruncated: Boolean = false,
)

/** Typed failure raised by [ApiModelCatalogPort] implementations across network, auth, upstream, and parse errors. */
class ApiModelCatalogException(
    val code: String,
    override val message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * Live BYOK model discovery: [credential] is either a just-typed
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

/** Returns a just-typed key, a valid vaulted credential marker, or blank for non-vault aliases. */
fun resolveCatalogCredential(
    currentApiKey: String,
    credentialAlias: String?,
): String {
    if (currentApiKey.isNotBlank()) return currentApiKey
    val trimmedAlias = credentialAlias?.trim().orEmpty()
    if (trimmedAlias.startsWith(ByokVaultCredentialMarker.ALIAS_PREFIX)) {
        val vaultId = ByokVaultCredentialMarker.vaultCredentialIdFromAlias(trimmedAlias)
        require(vaultId != null) { "Malformed vaulted credential alias." }
        return trimmedAlias
    }
    return ""
}
