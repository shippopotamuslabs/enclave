package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ResolveMediaProviderCapabilitiesUseCaseTest {
    private val getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase()
    private val apiModelCatalog = FakeApiModelCatalogPort()
    private val useCase =
        ResolveMediaProviderCapabilitiesUseCase(
            getProviderCapabilitiesUseCase = getProviderCapabilitiesUseCase,
            apiModelCatalog = apiModelCatalog,
        )

    @Test
    fun invoke_falModelWithOpenApiSchema_overridesVideoResolutions() =
        runTest {
            val provider =
                MediaProviderAsset(
                    id = MediaProviderId("fal-1"),
                    displayName = "fal",
                    provider = ApiProvider.FAL,
                    capability = MediaCapability.VIDEO,
                    credentialAlias = "vaulted:cred-1",
                    modelName = "fal-ai/happy-horse-1.0",
                )
            apiModelCatalog.modelResult =
                DiscoveredApiModel(
                    id = "fal-ai/happy-horse-1.0",
                    name = "Happy Horse",
                    isVideoGenerationCapable = true,
                    inputSchema =
                        ModelGenerationInputSchema(
                            resolutionOptions = listOf("720p", "1080p"),
                            videoDurationTokens = listOf("5s", "10s"),
                            aspectRatioOptions = listOf("16:9"),
                        ),
                )

            val capabilities =
                useCase(
                    mediaProvider = provider,
                    mediaCapability = MediaCapability.VIDEO,
                )

            assertEquals(listOf("720p", "1080p"), capabilities.supportedVideoResolutions)
            assertEquals(listOf(5, 10), capabilities.supportedVideoDurations)
            assertEquals(listOf("5s", "10s"), capabilities.supportedVideoDurationTokens)
            assertEquals(listOf(AspectRatio.SIXTEEN_NINE), capabilities.supportedAspectRatios)
        }

    @Test
    fun invoke_falImageModelWithResolutionEnum_exposesImageResolutionsWithoutQuality() =
        runTest {
            val provider =
                MediaProviderAsset(
                    id = MediaProviderId("fal-img"),
                    displayName = "fal",
                    provider = ApiProvider.FAL,
                    capability = MediaCapability.IMAGE,
                    credentialAlias = "vaulted:cred-2",
                    modelName = "fal-ai/flux/dev",
                )
            apiModelCatalog.modelResult =
                DiscoveredApiModel(
                    id = "fal-ai/flux/dev",
                    name = "Flux",
                    isImageGenerationCapable = true,
                    inputSchema =
                        ModelGenerationInputSchema(
                            resolutionOptions = listOf("512", "1K", "2K"),
                            aspectRatioOptions = listOf("1:1"),
                        ),
                )

            val capabilities =
                useCase(
                    mediaProvider = provider,
                    mediaCapability = MediaCapability.IMAGE,
                )

            assertEquals(emptyList<com.browntowndev.enclave.domain.model.media.GenerationQuality>(), capabilities.supportedImageQualities)
            assertEquals(listOf("512", "1K", "2K"), capabilities.supportedImageResolutions)
        }

    @Test
    fun invoke_nonFalProvider_returnsStaticCapabilities() =
        runTest {
            val provider =
                MediaProviderAsset(
                    id = MediaProviderId("openai-1"),
                    displayName = "OpenAI",
                    provider = ApiProvider.OPENAI,
                    capability = MediaCapability.VIDEO,
                    credentialAlias = "openai-key",
                    modelName = "sora",
                )

            val capabilities =
                useCase(
                    mediaProvider = provider,
                    mediaCapability = MediaCapability.VIDEO,
                )

            assertEquals(listOf(4, 8, 12), capabilities.supportedVideoDurations)
        }

    @Test
    fun invoke_vaultedFalProvider_forwardsVaultAliasToCatalog() =
        runTest {
            val provider =
                MediaProviderAsset(
                    id = MediaProviderId("fal-vault"),
                    displayName = "fal",
                    provider = ApiProvider.FAL,
                    capability = MediaCapability.IMAGE,
                    credentialAlias = "vaulted:cred-42",
                    modelName = "fal-ai/nano-banana-pro",
                )
            apiModelCatalog.modelResult =
                DiscoveredApiModel(
                    id = "fal-ai/nano-banana-pro",
                    name = "Nano Banana Pro",
                    isImageGenerationCapable = true,
                    inputSchema = ModelGenerationInputSchema(resolutionOptions = listOf("1K", "2K", "4K")),
                )

            val capabilities = useCase(mediaProvider = provider, mediaCapability = MediaCapability.IMAGE)

            assertEquals("vaulted:cred-42", apiModelCatalog.fetchModelCalls.single().credential)
            assertEquals(listOf("1K", "2K", "4K"), capabilities.supportedImageResolutions)
        }

    @Test
    fun invoke_falProviderWithoutByokKey_queriesCatalogWithBlankCredential() =
        runTest {
            val provider =
                MediaProviderAsset(
                    id = MediaProviderId("fal-provided"),
                    displayName = "fal",
                    provider = ApiProvider.FAL,
                    capability = MediaCapability.IMAGE,
                    credentialAlias = "missing-alias",
                    modelName = "fal-ai/nano-banana-pro",
                )
            apiModelCatalog.modelResult =
                DiscoveredApiModel(
                    id = "fal-ai/nano-banana-pro",
                    name = "Nano Banana Pro",
                    isImageGenerationCapable = true,
                    inputSchema = ModelGenerationInputSchema(resolutionOptions = listOf("1K", "4K")),
                )

            val capabilities = useCase(mediaProvider = provider, mediaCapability = MediaCapability.IMAGE)

            assertEquals("", apiModelCatalog.fetchModelCalls.single().credential)
            assertEquals(listOf("1K", "4K"), capabilities.supportedImageResolutions)
        }

    @Test
    fun resolve_falCatalogFailure_degradesToFallbackWithTypedError() =
        runTest {
            val provider =
                MediaProviderAsset(
                    id = MediaProviderId("fal-401"),
                    displayName = "fal",
                    provider = ApiProvider.FAL,
                    capability = MediaCapability.VIDEO,
                    credentialAlias = "vaulted:cred-bad",
                    modelName = "fal-ai/grok-imagine-ttv",
                )
            apiModelCatalog.failure =
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogException(
                    errorCode = com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.UPSTREAM_ERROR,
                    message = "fal model catalog failed (upstream_error): Upstream provider error.",
                )

            val resolution = useCase.resolve(mediaProvider = provider, mediaCapability = MediaCapability.VIDEO)

            val diagnostic = resolution.catalogError as CapabilitiesDiagnostic.CatalogFailure
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.UPSTREAM_ERROR,
                diagnostic.errorCode,
            )
            assertEquals(
                getProviderCapabilitiesUseCase("fal"),
                resolution.capabilities,
            )
        }

    @Test
    fun resolve_malformedVaultedAlias_degradesToFallbackWithInvalidCredentialError() =
        runTest {
            val provider =
                MediaProviderAsset(
                    id = MediaProviderId("fal-bad-alias"),
                    displayName = "fal",
                    provider = ApiProvider.FAL,
                    capability = MediaCapability.VIDEO,
                    credentialAlias = "vaulted:",
                    modelName = "fal-ai/grok-imagine-ttv",
                )

            val resolution = useCase.resolve(mediaProvider = provider, mediaCapability = MediaCapability.VIDEO)

            val diagnostic = resolution.catalogError as CapabilitiesDiagnostic.CatalogFailure
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.INVALID_CREDENTIAL,
                diagnostic.errorCode,
            )
            assertEquals(getProviderCapabilitiesUseCase("fal"), resolution.capabilities)
        }
}
