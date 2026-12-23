package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.infrastructure.inference.media.VideoGenerationPortImpl
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class VideoGenerationPortImplTest {
    private val studioRepository = FakeStudioPort()
    private val falAdapter = FakeFalVideoGenerationAdapter()
    private lateinit var port: VideoGenerationPortImpl

    @BeforeEach
    fun setup() {
        port = buildPort()
        studioRepository.mediaBytes["cache://reference.png"] = "png".toByteArray()
    }

    private fun buildPort(): VideoGenerationPortImpl =
        VideoGenerationPortImpl(
            studioRepository = studioRepository,
            falAdapter = falAdapter,
        )

    @Test
    fun generateVideo_nonFalProvider_returnsUnsupportedFailure() =
        runTest {
            val result = port.generateVideo("prompt", provider(ApiProvider.OPENAI), VideoGenerationSettings())

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is UnsupportedOperationException)
            assertTrue(falAdapter.calls.isEmpty())
        }

    @Test
    fun generateVideo_falProvider_routesToFalAdapter() =
        runTest {
            falAdapter.result = Result.success("fal".toByteArray())

            val result = port.generateVideo("prompt", provider(ApiProvider.FAL), VideoGenerationSettings())

            assertTrue(result.isSuccess)
            assertArrayEquals("fal".toByteArray(), result.getOrThrow())
            val call = falAdapter.calls.single()
            assertEquals("prompt", call.prompt)
            assertEquals(null, call.vaultCredentialId)
            assertEquals("custom-model", call.modelId)
            assertEquals(VideoGenerationSettings(), call.settings)
            assertEquals(null, call.referenceImage)
            assertEquals(false, call.supportsImageToVideo)
        }

    @Test
    fun generateVideo_vaultedFalProvider_passesCredentialId() =
        runTest {
            falAdapter.result = Result.success("fal".toByteArray())

            val result =
                port.generateVideo(
                    "prompt",
                    provider(ApiProvider.FAL, credentialAlias = "vaulted:cred-5"),
                    VideoGenerationSettings(),
                )

            assertTrue(result.isSuccess)
            assertEquals("cred-5", falAdapter.calls.single().vaultCredentialId)
        }

    @Test
    fun generateVideo_falProviderWithReferenceImage_loadsBytes() =
        runTest {
            falAdapter.result = Result.success("fal".toByteArray())

            val result =
                port.generateVideo(
                    prompt = "prompt",
                    provider = provider(ApiProvider.FAL).copy(tasks = setOf(MediaTask.IMAGE_TO_VIDEO)),
                    settings = VideoGenerationSettings(referenceImageUri = "cache://reference.png"),
                )

            assertTrue(result.isSuccess)
            val call = falAdapter.calls.single()
            assertTrue(call.referenceImage?.contentEquals("png".toByteArray()) == true)
            assertEquals(true, call.supportsImageToVideo)
        }

    @Test
    fun generateVideo_falProviderNullModelName_returnsConfigFailureWithoutCallingAdapter() =
        runTest {
            // ENC-950: an unselected fal model is a visible configuration
            // failure; no default model is substituted and no request runs.
            val result = port.generateVideo("prompt", provider(ApiProvider.FAL, modelName = null), VideoGenerationSettings())

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertTrue(
                result.exceptionOrNull()?.message?.contains("No fal model selected") == true,
            )
            assertTrue(falAdapter.calls.isEmpty())
        }

    @Test
    fun generateVideo_falProviderBlankModelName_returnsConfigFailureWithoutCallingAdapter() =
        runTest {
            val result = port.generateVideo("prompt", provider(ApiProvider.FAL, modelName = "  "), VideoGenerationSettings())

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertTrue(
                result.exceptionOrNull()?.message?.contains("No fal model selected") == true,
            )
            assertTrue(falAdapter.calls.isEmpty())
        }

    @Test
    fun generateVideo_falBlankModelWithReference_returnsConfigFailureBeforeTaskCheck() =
        runTest {
            // PR-Agent B: the config check runs before the reference/task
            // check, so a blank model with a reference image surfaces the
            // configuration error, not a misleading task-support message.
            val result =
                port.generateVideo(
                    "prompt",
                    provider(ApiProvider.FAL, modelName = null),
                    VideoGenerationSettings(referenceImageUri = "cache://reference.png"),
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertTrue(
                result.exceptionOrNull()?.message?.contains("No fal model selected") == true,
            )
            assertTrue(falAdapter.calls.isEmpty())
        }

    @Test
    fun generateVideo_unsupportedProvider_returnsFailure() =
        runTest {
            val result = port.generateVideo("prompt", provider(ApiProvider.ANTHROPIC), VideoGenerationSettings())

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is UnsupportedOperationException)
        }

    private fun provider(
        provider: ApiProvider,
        modelName: String? = "custom-model",
        credentialAlias: String = "alias",
    ): MediaProviderAsset =
        MediaProviderAsset(
            id = MediaProviderId("provider"),
            displayName = provider.displayName,
            provider = provider,
            capability = MediaCapability.VIDEO,
            modelName = modelName,
            credentialAlias = credentialAlias,
        )
}
