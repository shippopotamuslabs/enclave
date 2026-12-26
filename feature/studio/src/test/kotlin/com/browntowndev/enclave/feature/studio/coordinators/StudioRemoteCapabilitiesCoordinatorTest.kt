package com.browntowndev.enclave.feature.studio.coordinators

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.application.usecase.media.ResolveMediaProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities

@OptIn(ExperimentalCoroutinesApi::class)
class StudioRemoteCapabilitiesCoordinatorTest {
    @Test
    fun attach_falCatalog401_degradesToFallbackAndReportsExpectedErrorWithoutCrashing() =
        runTest {
            val catalog =
                FakeApiModelCatalogPort().apply {
                    failure =
                        ApiModelCatalogException(
                            errorCode = ApiModelCatalogErrorCode.UNAUTHENTICATED,
                            message = "fal model catalog failed (upstream_error): Upstream provider error.",
                        )
                }
            val errorHandler = FakeViewModelErrorHandler()
            val getProviderCapabilities = GetProviderCapabilitiesUseCase()
            val coordinator =
                StudioRemoteCapabilitiesCoordinator(
                    resolveMediaProviderCapabilitiesUseCase =
                        ResolveMediaProviderCapabilitiesUseCase(
                            getProviderCapabilitiesUseCase = getProviderCapabilities,
                            apiModelCatalog = catalog,
                        ),
                    errorHandler = errorHandler,
                )
            val falProvider =
                MediaProviderAsset(
                    id = MediaProviderId("fal-1"),
                    displayName = "fal.ai",
                    provider = ApiProvider.FAL,
                    capability = MediaCapability.VIDEO,
                    credentialAlias = "media-legacy",
                    modelName = "fal-ai/grok-imagine-ttv",
                )
            val activeProvider = MutableStateFlow<MediaProviderAsset?>(falProvider)
            val mediaType = MutableStateFlow(MediaCapability.VIDEO)
            val capabilities = MutableStateFlow<ProviderCapabilities?>(null)
            val isLoading = MutableStateFlow(false)
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
            try {
                coordinator.attach(
                    scope = scope,
                    activeProviderFlow = activeProvider,
                    mediaType = mediaType,
                    capabilities = capabilities,
                    isCapabilitiesLoading = isLoading,
                )
                advanceUntilIdle()

                assertFalse(isLoading.value)
                assertNotNull(capabilities.value)
                assertEquals(getProviderCapabilities("fal"), capabilities.value)
                assertEquals(1, errorHandler.handledRequests.size)
                val req = errorHandler.handledRequests.single()
                assertEquals("studio.capabilities.load", req.operationName)
                assertEquals(
                    com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.AUTH_UNAUTHENTICATED,
                    req.errorType,
                )
                assertEquals("Couldn't load model options. Using defaults. Sign in and try again.", req.userMessage)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun attach_updatedCredentialAliasAfterFailure_retriesAndReplacesFallback() =
        runTest {
            val catalog =
                FakeApiModelCatalogPort().apply {
                    failure =
                        ApiModelCatalogException(
                            errorCode = ApiModelCatalogErrorCode.UPSTREAM_CLIENT_ERROR,
                            message = "401",
                        )
                }
            val errorHandler = FakeViewModelErrorHandler()
            val coordinator =
                StudioRemoteCapabilitiesCoordinator(
                    resolveMediaProviderCapabilitiesUseCase =
                        ResolveMediaProviderCapabilitiesUseCase(
                            getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase(),
                            apiModelCatalog = catalog,
                        ),
                    errorHandler = errorHandler,
                )
            val falProvider =
                MediaProviderAsset(
                    id = MediaProviderId("fal-1"),
                    displayName = "fal.ai",
                    provider = ApiProvider.FAL,
                    capability = MediaCapability.VIDEO,
                    credentialAlias = "vaulted:bad",
                    modelName = "fal-ai/grok-imagine-ttv",
                )
            val activeProvider = MutableStateFlow<MediaProviderAsset?>(falProvider)
            val mediaType = MutableStateFlow(MediaCapability.VIDEO)
            val capabilities = MutableStateFlow<ProviderCapabilities?>(null)
            val isLoading = MutableStateFlow(false)
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
            try {
                coordinator.attach(
                    scope = scope,
                    activeProviderFlow = activeProvider,
                    mediaType = mediaType,
                    capabilities = capabilities,
                    isCapabilitiesLoading = isLoading,
                )
                advanceUntilIdle()
                assertEquals(1, errorHandler.handledRequests.size)

                catalog.failure = null
                catalog.modelResult =
                    DiscoveredApiModel(
                        id = "fal-ai/grok-imagine-ttv",
                        inputSchema = ModelGenerationInputSchema(resolutionOptions = listOf("1080p")),
                    )
                activeProvider.value = falProvider.copy(credentialAlias = "vaulted:good")
                advanceUntilIdle()

                assertEquals(listOf("1080p"), capabilities.value?.supportedVideoResolutions)
                assertEquals(2, catalog.fetchModelCalls.size)
            } finally {
                scope.cancel()
            }
        }
}
