package com.browntowndev.enclave.feature.studio.coordinators

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.application.usecase.media.ResolveMediaProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities

@OptIn(ExperimentalCoroutinesApi::class)
class StudioRemoteCapabilitiesCoordinatorTest {
    @Test
    fun attach_falCatalog401_degradesToFallbackAndReportsCatalogErrorWithoutCrashing() =
        runTest {
            val catalog =
                FakeApiModelCatalogPort().apply {
                    failure =
                        ApiModelCatalogException(
                            code = "upstream_error",
                            message = "fal model catalog failed (upstream_error): Upstream provider error.",
                        )
                }
            val getProviderCapabilities = GetProviderCapabilitiesUseCase()
            val coordinator =
                StudioRemoteCapabilitiesCoordinator(
                    resolveMediaProviderCapabilitiesUseCase =
                        ResolveMediaProviderCapabilitiesUseCase(
                            getProviderCapabilitiesUseCase = getProviderCapabilities,
                            apiModelCatalog = catalog,
                        ),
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
            val errors = mutableListOf<ApiModelCatalogException>()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
            try {
                coordinator.attach(
                    scope = scope,
                    activeProviderFlow = activeProvider,
                    mediaType = mediaType,
                    capabilities = capabilities,
                    isCapabilitiesLoading = isLoading,
                    onCatalogError = { errors += it },
                )
                advanceUntilIdle()

                assertFalse(isLoading.value)
                assertNotNull(capabilities.value)
                assertEquals(getProviderCapabilities("fal"), capabilities.value)
                assertEquals(listOf("upstream_error"), errors.map { it.code })
            } finally {
                scope.cancel()
            }
        }
}
