package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema

/**
 * Shared fal input-schema lookup (ENC-950): the single catalog fetch
 * behind both `ResolveMediaProviderCapabilitiesUseCase` and the image
 * generation port's reference-image descriptor resolution. Owns only
 * the FAL gate, the selected-id trim, and the fetch projection —
 * callers keep their own gating (blank apiKey, reference-image
 * presence) and failure policy. Catalog exceptions propagate.
 *
 * Producer gap: the catalog seam serves no fal schemas today
 * (ENC-1168 follow-on), so this returns null in production until a
 * server catalog supplies them.
 */
suspend fun ApiModelCatalogPort.fetchFalInputSchema(
    providerAsset: MediaProviderAsset,
    apiKey: String,
): ModelGenerationInputSchema? {
    if (providerAsset.provider != ApiProvider.FAL) return null
    val modelId =
        providerAsset.modelName?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return fetchModel(
        provider = ApiProvider.FAL,
        credential = apiKey,
        modelId = modelId,
        baseUrl = providerAsset.baseUrl,
    )?.inputSchema
}
