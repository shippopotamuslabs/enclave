package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.domain.model.media.toProviderCapabilities
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.usecase.byok.resolveCatalogCredential
import javax.inject.Inject

open class ResolveMediaProviderCapabilitiesUseCase
    @Inject
    constructor(
        private val getProviderCapabilitiesUseCase: GetProviderCapabilitiesUseCase,
        private val apiModelCatalog: ApiModelCatalogPort,
        private val apiKeyProvider: ApiKeyProviderPort,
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
            val providerAsset =
                mediaProvider?.takeIf { it.provider == ApiProvider.FAL } ?: return null
            val credential =
                resolveCatalogCredential(
                    currentApiKey = "",
                    credentialAlias = providerAsset.credentialAlias,
                    apiKeyProvider = apiKeyProvider,
                ).trim()
            return apiModelCatalog.fetchFalInputSchema(providerAsset, credential)
        }
    }
