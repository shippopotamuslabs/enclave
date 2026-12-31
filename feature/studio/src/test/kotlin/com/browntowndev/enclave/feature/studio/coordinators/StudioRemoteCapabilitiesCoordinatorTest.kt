package com.browntowndev.enclave.feature.studio.coordinators

import app.cash.turbine.test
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
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

@OptIn(ExperimentalCoroutinesApi::class)
class StudioRemoteCapabilitiesCoordinatorTest {
    @Test
    fun attach_falCatalogUpstreamClientError_degradesToFallbackAndReportsExpectedError() =
        runTest {
            val catalog =
                FakeApiModelCatalogPort().apply {
                    failure =
                        ApiModelCatalogException(
                            errorCode = ApiModelCatalogErrorCode.UPSTREAM_CLIENT_ERROR,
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
            val falProvider = falAsset(credentialAlias = "media-legacy")
            val activeProvider = MutableStateFlow<MediaProviderAsset?>(falProvider)
            val mediaType = MutableStateFlow(MediaCapability.VIDEO)
            val capabilities = MutableStateFlow<ProviderCapabilities?>(null)
            val isLoading = MutableStateFlow(false)
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
            try {
                capabilities.test {
                    awaitItem()
                    coordinator.attach(
                        scope = scope,
                        activeProviderFlow = activeProvider,
                        mediaType = mediaType,
                        capabilities = capabilities,
                        isCapabilitiesLoading = isLoading,
                    )
                    advanceUntilIdle()
                    val fallback = awaitItem()
                    assertNotNull(fallback)
                    assertEquals(getProviderCapabilities("fal"), fallback)
                    cancelAndIgnoreRemainingEvents()
                }
                assertFalse(isLoading.value)
                assertEquals(1, errorHandler.handledRequests.size)
                val req = errorHandler.handledRequests.single()
                assertEquals("studio.capabilities.load", req.operationName)
                assertEquals(FailureClassification.EXPECTED, req.classification)
                assertEquals(OperationErrorType.HTTP_4XX, req.errorType)
                assertEquals("Couldn't load model options. Using defaults. Try again later.", req.userMessage)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun attach_falCatalogServerError_degradesToFallbackAndReportsExceptionalError() =
        runTest {
            val catalog =
                FakeApiModelCatalogPort().apply {
                    failure =
                        ApiModelCatalogException(
                            errorCode = ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR,
                            message = "fal model catalog failed (upstream_error): Server error.",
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
            val activeProvider = MutableStateFlow<MediaProviderAsset?>(falAsset(credentialAlias = "vaulted:abc"))
            val mediaType = MutableStateFlow(MediaCapability.VIDEO)
            val capabilities = MutableStateFlow<ProviderCapabilities?>(null)
            val isLoading = MutableStateFlow(false)
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
            try {
                capabilities.test {
                    awaitItem()
                    coordinator.attach(
                        scope = scope,
                        activeProviderFlow = activeProvider,
                        mediaType = mediaType,
                        capabilities = capabilities,
                        isCapabilitiesLoading = isLoading,
                    )
                    advanceUntilIdle()
                    assertEquals(getProviderCapabilities("fal"), awaitItem())
                    cancelAndIgnoreRemainingEvents()
                }
                assertEquals(1, errorHandler.handledRequests.size)
                val req = errorHandler.handledRequests.single()
                assertEquals(FailureClassification.EXCEPTIONAL, req.classification)
                assertEquals(OperationErrorType.HTTP_5XX, req.errorType)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun attach_falCatalogMalformedResponse_degradesToFallbackAndReportsUnknownError() =
        runTest {
            val catalog =
                FakeApiModelCatalogPort().apply {
                    failure =
                        ApiModelCatalogException(
                            errorCode = ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                            message = "fal model catalog failed (malformed_response): Malformed.",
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
            val activeProvider = MutableStateFlow<MediaProviderAsset?>(falAsset(credentialAlias = "vaulted:abc"))
            val mediaType = MutableStateFlow(MediaCapability.VIDEO)
            val capabilities = MutableStateFlow<ProviderCapabilities?>(null)
            val isLoading = MutableStateFlow(false)
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
            try {
                capabilities.test {
                    awaitItem()
                    coordinator.attach(
                        scope = scope,
                        activeProviderFlow = activeProvider,
                        mediaType = mediaType,
                        capabilities = capabilities,
                        isCapabilitiesLoading = isLoading,
                    )
                    advanceUntilIdle()
                    assertEquals(getProviderCapabilities("fal"), awaitItem())
                    cancelAndIgnoreRemainingEvents()
                }
                assertEquals(1, errorHandler.handledRequests.size)
                val req = errorHandler.handledRequests.single()
                assertEquals(FailureClassification.EXCEPTIONAL, req.classification)
                assertEquals(OperationErrorType.UNKNOWN, req.errorType)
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
                            errorCode = ApiModelCatalogErrorCode.INVALID_CREDENTIAL,
                            message = "fal model catalog failed (byok_key_rejected): Key rejected.",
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
            val falProvider = falAsset(credentialAlias = "vaulted:bad")
            val activeProvider = MutableStateFlow<MediaProviderAsset?>(falProvider)
            val mediaType = MutableStateFlow(MediaCapability.VIDEO)
            val capabilities = MutableStateFlow<ProviderCapabilities?>(null)
            val isLoading = MutableStateFlow(false)
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
            try {
                capabilities.test {
                    awaitItem()
                    coordinator.attach(
                        scope = scope,
                        activeProviderFlow = activeProvider,
                        mediaType = mediaType,
                        capabilities = capabilities,
                        isCapabilitiesLoading = isLoading,
                    )
                    advanceUntilIdle()
                    assertNotNull(awaitItem())
                    assertEquals(1, errorHandler.handledRequests.size)
                    assertEquals(
                        OperationErrorType.VALIDATION_FAILED,
                        errorHandler.handledRequests.single().errorType,
                    )

                    catalog.failure = null
                    catalog.modelResult =
                        DiscoveredApiModel(
                            id = "fal-ai/grok-imagine-ttv",
                            inputSchema = ModelGenerationInputSchema(resolutionOptions = listOf("1080p")),
                        )
                    activeProvider.value = falProvider.copy(credentialAlias = "vaulted:good")
                    advanceUntilIdle()

                    assertEquals(null, awaitItem())
                    assertEquals(listOf("1080p"), awaitItem()?.supportedVideoResolutions)
                    cancelAndIgnoreRemainingEvents()
                }
            } finally {
                scope.cancel()
            }
        }

    private fun falAsset(credentialAlias: String): MediaProviderAsset =
        MediaProviderAsset(
            id = MediaProviderId("fal-1"),
            displayName = "fal.ai",
            provider = ApiProvider.FAL,
            capability = MediaCapability.VIDEO,
            credentialAlias = credentialAlias,
            modelName = "fal-ai/grok-imagine-ttv",
        )
}
