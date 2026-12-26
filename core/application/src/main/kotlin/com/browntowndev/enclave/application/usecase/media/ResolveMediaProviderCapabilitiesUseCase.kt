package com.browntowndev.enclave.application.usecase.media

import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.domain.model.media.toProviderCapabilities

sealed interface CapabilitiesDiagnostic {
    data class CatalogFailure(
        val errorCode: ApiModelCatalogErrorCode,
        val message: String,
        val cause: Throwable? = null,
    ) : CapabilitiesDiagnostic
}

data class CapabilitiesResolution(
    val capabilities: ProviderCapabilities,
    val catalogError: CapabilitiesDiagnostic? = null,
)

open class ResolveMediaProviderCapabilitiesUseCase
    @Inject
    constructor(
        private val getProviderCapabilitiesUseCase: GetProviderCapabilitiesUseCase,
        private val apiModelCatalog: ApiModelCatalogPort,
    ) {
        open suspend operator fun invoke(
            mediaProvider: MediaProviderAsset?,
            mediaCapability: MediaCapability,
        ): ProviderCapabilities = resolve(mediaProvider, mediaCapability).capabilities

        open suspend fun resolve(
            mediaProvider: MediaProviderAsset?,
            mediaCapability: MediaCapability,
        ): CapabilitiesResolution {
            val fallback =
                getProviderCapabilitiesUseCase(
                    mediaProvider?.provider?.name?.lowercase(),
                )
            val schema =
                try {
                    loadFalInputSchema(mediaProvider)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: ApiModelCatalogException) {
                    return CapabilitiesResolution(
                        capabilities = fallback,
                        catalogError =
                            CapabilitiesDiagnostic.CatalogFailure(
                                errorCode = error.errorCode,
                                message = error.message,
                                cause = error,
                            ),
                    )
                }
            return CapabilitiesResolution(
                capabilities = schema?.toProviderCapabilities(mediaCapability, fallback) ?: fallback,
            )
        }

        private suspend fun loadFalInputSchema(mediaProvider: MediaProviderAsset?): ModelGenerationInputSchema? {
            val providerAsset = mediaProvider ?: return null
            return apiModelCatalog.fetchFalInputSchema(providerAsset)
        }
    }
