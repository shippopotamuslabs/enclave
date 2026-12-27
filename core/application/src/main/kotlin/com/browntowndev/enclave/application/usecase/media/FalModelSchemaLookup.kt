package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.resolveCatalogCredential
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema

/**
 * Shared fal input-schema lookup backed by `providedFalModelCatalog`:
 * owns the FAL gate, credential resolution, selected-id trim, and fetch
 * projection. Catalog exceptions propagate.
 */
suspend fun ApiModelCatalogPort.fetchFalInputSchema(
    providerAsset: MediaProviderAsset,
): ModelGenerationInputSchema? {
    if (providerAsset.provider != ApiProvider.FAL) return null
    val modelId =
        providerAsset.modelName?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val credential =
        resolveCatalogCredential(
            currentApiKey = "",
            credentialAlias = providerAsset.credentialAlias,
        )
    return fetchModel(
        provider = ApiProvider.FAL,
        credential = credential,
        modelId = modelId,
        baseUrl = providerAsset.baseUrl,
    )?.inputSchema
}
