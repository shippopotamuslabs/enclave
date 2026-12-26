package com.browntowndev.enclave.feature.studio.coordinators

import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.usecase.media.ResolveMediaProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

@OptIn(ExperimentalCoroutinesApi::class)
class StudioRemoteCapabilitiesCoordinator
    @Inject
    constructor(
        private val resolveMediaProviderCapabilitiesUseCase: ResolveMediaProviderCapabilitiesUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        fun attach(
            scope: CoroutineScope,
            activeProviderFlow: Flow<MediaProviderAsset?>,
            mediaType: Flow<MediaCapability>,
            capabilities: MutableStateFlow<ProviderCapabilities?>,
            isCapabilitiesLoading: MutableStateFlow<Boolean>,
        ) {
            combine(activeProviderFlow, mediaType) { provider, mediaCapability ->
                provider to mediaCapability
            }.distinctUntilChanged { previous, next ->
                previous.second == next.second &&
                    remoteCapabilitiesRequestKey(previous.first) ==
                    remoteCapabilitiesRequestKey(next.first)
            }.flatMapLatest { (provider, mediaCapability) ->
                if (provider == null) {
                    // Local image-generation assignments expose capabilities via MultimodalViewModel's
                    // localImageCapabilitiesFlow; do not overwrite that state from the remote path.
                    kotlinx.coroutines.flow.emptyFlow()
                } else {
                    flow {
                        if (requiresRemoteCapabilities(provider)) {
                            emit(CapabilitiesLoadSnapshot(isLoading = true, capabilities = null))
                        }
                        val resolved =
                            resolveMediaProviderCapabilitiesUseCase.resolve(
                                mediaProvider = provider,
                                mediaCapability = mediaCapability,
                            )
                        emit(
                            CapabilitiesLoadSnapshot(
                                isLoading = false,
                                capabilities = resolved.capabilities,
                                catalogError = resolved.catalogError,
                            ),
                        )
                    }
                }
            }.onEach { snapshot ->
                isCapabilitiesLoading.value = snapshot.isLoading
                capabilities.value = snapshot.capabilities
                snapshot.catalogError?.let { error ->
                    errorHandler.handleExpected(
                        operationName = OPERATION_NAME,
                        userMessage = "Couldn't load model options. Using defaults. Check your connection or API key and try again.",
                        cause = error,
                        errorType = error.toOperationErrorType(),
                    )
                }
            }.launchIn(scope)
        }

        fun requiresRemoteCapabilitiesLoading(provider: MediaProviderAsset?): Boolean = requiresRemoteCapabilities(provider)

        private data class CapabilitiesLoadSnapshot(
            val isLoading: Boolean,
            val capabilities: ProviderCapabilities?,
            val catalogError: ApiModelCatalogException? = null,
        )

        private fun requiresRemoteCapabilities(provider: MediaProviderAsset?): Boolean {
            if (provider == null || provider.provider != ApiProvider.FAL) return false
            return !provider.modelName.isNullOrBlank()
        }

        private fun remoteCapabilitiesRequestKey(provider: MediaProviderAsset?): String =
            buildString {
                append(provider?.id?.value.orEmpty())
                append('|')
                append(provider?.provider?.name.orEmpty())
                append('|')
                append(provider?.modelName.orEmpty())
                append('|')
                append(provider?.credentialAlias.orEmpty())
            }

        private fun ApiModelCatalogException.toOperationErrorType(): OperationErrorType =
            when (errorCode) {
                ApiModelCatalogErrorCode.UNAUTHENTICATED -> OperationErrorType.AUTH_UNAUTHENTICATED
                ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED -> OperationErrorType.RESOURCE_NOT_FOUND
                ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER -> OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED
                ApiModelCatalogErrorCode.INVALID_CREDENTIAL -> OperationErrorType.VALIDATION_FAILED
                ApiModelCatalogErrorCode.NETWORK_ERROR -> OperationErrorType.NETWORK_OFFLINE
                ApiModelCatalogErrorCode.MALFORMED_RESPONSE -> OperationErrorType.HTTP_5XX
                ApiModelCatalogErrorCode.UPSTREAM_ERROR ->
                    when (httpStatus) {
                        in HTTP_CLIENT_ERROR_RANGE -> OperationErrorType.HTTP_4XX
                        else -> OperationErrorType.HTTP_5XX
                    }
            }

        private companion object {
            const val OPERATION_NAME = "studio.capabilities.load"
            val HTTP_CLIENT_ERROR_RANGE = 400..499
        }
    }
