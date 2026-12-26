package com.browntowndev.enclave.application.usecase.media

import javax.inject.Inject
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.domain.model.media.toProviderCapabilities

open class ResolveMediaProviderCapabilitiesUseCase
    @Inject
    constructor(
        private val getProviderCapabilitiesUseCase: GetProviderCapabilitiesUseCase,
        private val apiModelCatalog: ApiModelCatalogPort,
    ) {
        open suspend operator fun invoke(
            mediaProvider: MediaProviderAsset?,
            mediaCapability: MediaCapability,
        ): ProviderCapabilities {
            val fallback =
                getProviderCapabilitiesUseCase(
                    mediaProvider?.provider?.name?.lowercase(),
                )
            val schema = loadFalInputSchema(mediaProvider)
            return schema?.toProviderCapabilities(mediaCapability, fallback) ?: fallback
        }

        private suspend fun loadFalInputSchema(mediaProvider: MediaProviderAsset?): ModelGenerationInputSchema? {
            val providerAsset = mediaProvider ?: return null
            return apiModelCatalog.fetchFalInputSchema(providerAsset)
        }
    }
