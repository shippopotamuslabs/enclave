package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

data class ApiModelCatalogResult(
    val models: List<DiscoveredApiModel>,
    val isTruncated: Boolean = false,
)

/**
 * Live BYOK model discovery (ENC-1035): [credential] is either a raw
 * provider key (a just-typed key or a device-stored key) or a vault
 * marker alias (`vaulted:<credentialId>`, see
 * `ByokVaultCredentialMarker`) naming the server-vaulted credential.
 * Implementations forward it to the Enclave proxy function, which
 * alone chooses the key branch server-side; the Provided catalog
 * never constrains the result.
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
