package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.settings.GetLiveVoiceProvidersUseCase
import com.browntowndev.enclave.application.usecase.settings.GetTtsProvidersUseCase
import com.browntowndev.enclave.application.usecase.settings.ResolveAssignedModelSelectionUseCase
import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeAudioPlayer
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLiveVoiceProviderRepository
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeTtsProviderPort
import com.browntowndev.enclave.core.testing.FakeTtsService
import com.browntowndev.enclave.core.testing.FakeTtsServiceFactory
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.TtsCredential
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class PlayTtsAudioUseCaseTest {
    @Test
    fun `invoke synthesizes and plays audio on success`() =
        runTest {
            val ttsAsset = TtsProviderAsset(TtsProviderId("1"), "OpenAI", ApiProvider.OPENAI, "alloy", null, null, "alias-1")
            val defaultModelRepository = FakeDefaultModelPort()
            val ttsProviderRepository = FakeTtsProviderPort()
            defaultModelRepository.seed(
                DefaultModelAssignment(modelType = ModelType.TTS, ttsProviderId = ttsAsset.id),
            )
            ttsProviderRepository.emit(listOf(ttsAsset))
            val resolveSelectionUseCase =
                ResolveAssignedModelSelectionUseCase(
                    GetDefaultModelsUseCaseImpl(defaultModelRepository),
                    GetLocalModelAssetsUseCaseImpl(FakeLocalModelPort()),
                    GetApiModelAssetsUseCaseImpl(FakeApiModelPort()),
                    GetTtsProvidersUseCase(ttsProviderRepository),
                    GetLiveVoiceProvidersUseCase(FakeLiveVoiceProviderRepository()),
                )
            val audioBytes = byteArrayOf(1, 2, 3)
            val ttsService = FakeTtsService()
            ttsService.synthesizeResult = Result.success(audioBytes)
            val ttsFactory = FakeTtsServiceFactory()
            ttsFactory.batchService = ttsService
            val audioPlayer = FakeAudioPlayer()
            val apiKeyProvider = FakeApiKeyProvider()
            apiKeyProvider.saveApiKey("alias-1", "sk-test")
            val useCase = PlayTtsAudioUseCase(resolveSelectionUseCase, ttsFactory, audioPlayer, apiKeyProvider)

            val result = useCase("Hello")

            assertTrue(result.isSuccess)
            assertEquals(
                listOf(FakeTtsServiceFactory.CreateCall(ApiProvider.OPENAI, TtsCredential.DeviceKey("sk-test"), null)),
                ttsFactory.createCalls,
            )
            assertEquals(
                listOf(FakeTtsService.SynthesizeCall("Hello", "alloy", null)),
                ttsService.synthesizeCalls,
            )
            assertEquals(1, audioPlayer.playAudioCalls.size)
            assertTrue(audioPlayer.playAudioCalls.single().contentEquals(audioBytes))
        }

    @Test
    fun `invoke returns failure when no TTS provider is assigned`() =
        runTest {
            val useCase = createUseCase(assignTts = false, seedTtsAsset = false, saveApiKey = false)

            val result = useCase("Hello")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals("No TTS provider assigned.", result.exceptionOrNull()?.message)
        }

    @Test
    fun `invoke returns failure when assigned TTS selection is invalid`() =
        runTest {
            val useCase =
                createUseCase(
                    assignTts = false,
                    seedTtsAsset = false,
                    saveApiKey = false,
                    localTtsAssignment = true,
                )

            val result = useCase("Hello")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals("Assigned TTS model selection is invalid.", result.exceptionOrNull()?.message)
        }

    @Test
    fun `invoke returns failure when API key is missing for the TTS provider`() =
        runTest {
            val useCase = createUseCase(assignTts = true, seedTtsAsset = true, saveApiKey = false)

            val result = useCase("Hello")

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals(
                "API key not found for TTS provider: OpenAI",
                result.exceptionOrNull()?.message,
            )
        }

    @Test
    fun `invoke propagates CancellationException instead of returning failure`() =
        runTest {
            val cancellation = CancellationException("cancelled")
            val useCase =
                createUseCase(
                    assignTts = true,
                    seedTtsAsset = true,
                    saveApiKey = true,
                    synthesizeFailure = cancellation,
                )

            val error = assertFailsWith<CancellationException> { useCase("Hello") }

            assertSame(cancellation, error)
        }

    private fun createUseCase(
        assignTts: Boolean,
        seedTtsAsset: Boolean,
        saveApiKey: Boolean,
        synthesizeFailure: Throwable? = null,
        localTtsAssignment: Boolean = false,
    ): PlayTtsAudioUseCase {
        val ttsAsset =
            TtsProviderAsset(TtsProviderId("1"), "OpenAI", ApiProvider.OPENAI, "alloy", null, null, "alias-1")
        val defaultModelRepository = FakeDefaultModelPort()
        val ttsProviderRepository = FakeTtsProviderPort()
        val localModelRepository = FakeLocalModelPort()
        if (assignTts) {
            defaultModelRepository.seed(
                DefaultModelAssignment(modelType = ModelType.TTS, ttsProviderId = ttsAsset.id),
            )
        }
        if (localTtsAssignment) {
            val localConfigId = LocalModelConfigurationId("local-tts-config")
            defaultModelRepository.seed(
                DefaultModelAssignment(modelType = ModelType.TTS, localConfigId = localConfigId),
            )
            localModelRepository.setAssets(
                listOf(
                    LocalModelAsset(
                        metadata =
                            LocalModelMetadata(
                                id = LocalModelId("local-tts"),
                                displayName = "Local TTS",
                                huggingFaceModelName = "local/tts",
                                remoteFileName = "tts.gguf",
                                localFileName = "tts.gguf",
                                sha256 = "tts-sha",
                                sizeInBytes = 100L,
                                modelFileFormat = ModelFileFormat.GGUF,
                            ),
                        configurations =
                            listOf(
                                LocalModelConfiguration(
                                    id = localConfigId,
                                    localModelId = LocalModelId("local-tts"),
                                    displayName = "Local TTS",
                                    maxTokens = 512,
                                    contextWindow = 4096,
                                    temperature = 0.7,
                                    topP = 0.95,
                                    topK = 40,
                                    repetitionPenalty = 1.0,
                                    systemPrompt = "",
                                ),
                            ),
                    ),
                ),
            )
        }
        ttsProviderRepository.emit(if (seedTtsAsset) listOf(ttsAsset) else emptyList())
        val resolveSelectionUseCase =
            ResolveAssignedModelSelectionUseCase(
                GetDefaultModelsUseCaseImpl(defaultModelRepository),
                GetLocalModelAssetsUseCaseImpl(localModelRepository),
                GetApiModelAssetsUseCaseImpl(FakeApiModelPort()),
                GetTtsProvidersUseCase(ttsProviderRepository),
                GetLiveVoiceProvidersUseCase(FakeLiveVoiceProviderRepository()),
            )
        val ttsService = FakeTtsService()
        ttsService.synthesizeResult =
            synthesizeFailure?.let { Result.failure(it) } ?: Result.success(byteArrayOf(1, 2, 3))
        val ttsFactory = FakeTtsServiceFactory()
        ttsFactory.batchService = ttsService
        val apiKeyProvider = FakeApiKeyProvider()
        if (saveApiKey) {
            apiKeyProvider.saveApiKey("alias-1", "sk-test")
        }
        return PlayTtsAudioUseCase(resolveSelectionUseCase, ttsFactory, FakeAudioPlayer(), apiKeyProvider)
    }
}
