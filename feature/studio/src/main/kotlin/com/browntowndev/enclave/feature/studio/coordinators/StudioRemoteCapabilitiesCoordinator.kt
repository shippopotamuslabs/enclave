package com.browntowndev.enclave.feature.studio.coordinators

import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.usecase.media.CapabilitiesDiagnostic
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
            }.distinctUntilChangedBy { (provider, mediaCapability) ->
                CapabilitiesRequestKey(
                    id = provider?.id?.value.orEmpty(),
                    provider = provider?.provider?.name.orEmpty(),
                    modelName = provider?.modelName.orEmpty(),
                    credentialAlias = provider?.credentialAlias.orEmpty(),
                    mediaCapability = mediaCapability,
                )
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
                snapshot.catalogError?.let { diagnostic ->
                    when (diagnostic) {
                        is CapabilitiesDiagnostic.CatalogFailure -> reportCatalogFailure(diagnostic)
                    }
                }
            }.launchIn(scope)
        }

        fun requiresRemoteCapabilitiesLoading(provider: MediaProviderAsset?): Boolean = requiresRemoteCapabilities(provider)

        private data class CapabilitiesLoadSnapshot(
            val isLoading: Boolean,
            val capabilities: ProviderCapabilities?,
            val catalogError: CapabilitiesDiagnostic? = null,
        )

        private data class CapabilitiesRequestKey(
            val id: String,
            val provider: String,
            val modelName: String,
            val credentialAlias: String,
            val mediaCapability: MediaCapability,
        )

        private fun requiresRemoteCapabilities(provider: MediaProviderAsset?): Boolean {
            if (provider == null || provider.provider != ApiProvider.FAL) return false
            return !provider.modelName.isNullOrBlank()
        }

        private fun reportCatalogFailure(failure: CapabilitiesDiagnostic.CatalogFailure) {
            val errorType = failure.errorCode.toOperationErrorType()
            if (failure.errorCode.isExpectedRejection()) {
                errorHandler.handleExpected(
                    operationName = OPERATION_NAME,
                    userMessage = failure.errorCode.toUserMessage(),
                    cause = failure.cause,
                    errorType = errorType,
                    devMessage = failure.message,
                )
            } else {
                errorHandler.handleExceptional(
                    operationName = OPERATION_NAME,
                    cause = failure.cause,
                    errorType = errorType,
                    devMessage = failure.message,
                )
            }
        }

        private fun ApiModelCatalogErrorCode.isExpectedRejection(): Boolean =
            when (this) {
                ApiModelCatalogErrorCode.UNAUTHENTICATED,
                ApiModelCatalogErrorCode.NOT_ENTITLED,
                ApiModelCatalogErrorCode.RATE_LIMITED,
                ApiModelCatalogErrorCode.INVALID_CREDENTIAL,
                ApiModelCatalogErrorCode.NETWORK_ERROR,
                ApiModelCatalogErrorCode.UPSTREAM_CLIENT_ERROR,
                -> true
                ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED,
                ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER,
                ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR,
                ApiModelCatalogErrorCode.UPSTREAM_ERROR,
                -> false
            }

        private fun ApiModelCatalogErrorCode.toOperationErrorType(): OperationErrorType =
            when (this) {
                ApiModelCatalogErrorCode.UNAUTHENTICATED -> OperationErrorType.AUTH_UNAUTHENTICATED
                ApiModelCatalogErrorCode.NOT_ENTITLED -> OperationErrorType.AUTH_NOT_ENTITLED
                ApiModelCatalogErrorCode.RATE_LIMITED -> OperationErrorType.RATE_LIMITED
                ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED -> OperationErrorType.RESOURCE_NOT_FOUND
                ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER -> OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED
                ApiModelCatalogErrorCode.INVALID_CREDENTIAL -> OperationErrorType.VALIDATION_FAILED
                ApiModelCatalogErrorCode.NETWORK_ERROR -> OperationErrorType.NETWORK_OFFLINE
                ApiModelCatalogErrorCode.UPSTREAM_CLIENT_ERROR -> OperationErrorType.HTTP_4XX
                ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR -> OperationErrorType.HTTP_5XX
                ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                ApiModelCatalogErrorCode.UPSTREAM_ERROR,
                -> OperationErrorType.UNKNOWN
            }

        private fun ApiModelCatalogErrorCode.toUserMessage(): String =
            when (this) {
                ApiModelCatalogErrorCode.UNAUTHENTICATED ->
                    "Couldn't load model options. Using defaults. Sign in and try again."
                ApiModelCatalogErrorCode.NOT_ENTITLED ->
                    "Couldn't load model options. Using defaults. Check your plan in Settings."
                ApiModelCatalogErrorCode.NETWORK_ERROR ->
                    "Couldn't load model options. Using defaults. Check your connection and try again."
                ApiModelCatalogErrorCode.INVALID_CREDENTIAL ->
                    "Couldn't load model options. Using defaults. Update your API key in Settings."
                ApiModelCatalogErrorCode.RATE_LIMITED ->
                    "Couldn't load model options. Using defaults. Wait a moment and try again."
                else ->
                    "Couldn't load model options. Using defaults. Try again later."
            }

        private companion object {
            const val OPERATION_NAME = "studio.capabilities.load"
        }
    }
