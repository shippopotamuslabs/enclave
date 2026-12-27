package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GetModelDisplayNameUseCaseTest {
    private val activeModelProvider = FakeActiveModelProvider()
    private val useCase = GetModelDisplayNameUseCase(activeModelProvider)

    @Test
    fun `SCN-USECASE-001 get model display name returns asset label`() =
        runTest {
            activeModelProvider.configuration =
                ActiveModelConfiguration(
                    id = LocalModelConfigurationId("cfg-fast"),
                    isLocal = true,
                    name = "Gemma 4 E4B",
                    modelId = "gemma-4-E4B-it.litertlm",
                    systemPrompt = null,
                    temperature = null,
                    topK = null,
                    topP = null,
                    maxTokens = null,
                    minP = null,
                    repetitionPenalty = null,
                    contextWindow = null,
                    thinkingEnabled = false,
                )

            assertEquals(
                ModelDisplayNameResult.Resolved("Gemma 4 E4B", ModelSource.ON_DEVICE),
                useCase(ModelType.DEFAULT),
            )
        }

    @Test
    fun `api configuration resolves with API source`() =
        runTest {
            activeModelProvider.configuration =
                ActiveModelConfiguration(
                    id = LocalModelConfigurationId("cfg-api"),
                    isLocal = false,
                    name = "GPT-4o",
                    modelId = "gpt-4o",
                    systemPrompt = null,
                    temperature = null,
                    topK = null,
                    topP = null,
                    maxTokens = null,
                    minP = null,
                    repetitionPenalty = null,
                    contextWindow = null,
                    thinkingEnabled = false,
                )

            assertEquals(
                ModelDisplayNameResult.Resolved("GPT-4o", ModelSource.API),
                useCase(ModelType.DEFAULT),
            )
        }

    @Test
    fun `provided configuration resolves with PROVIDED source`() =
        runTest {
            activeModelProvider.configuration =
                ActiveModelConfiguration(
                    id = LocalModelConfigurationId("cfg-provided"),
                    isLocal = false,
                    name = "Cloud Model",
                    modelId = "cloud-1",
                    systemPrompt = null,
                    temperature = null,
                    topK = null,
                    topP = null,
                    maxTokens = null,
                    minP = null,
                    repetitionPenalty = null,
                    contextWindow = null,
                    thinkingEnabled = false,
                    isProvided = true,
                )

            assertEquals(
                ModelDisplayNameResult.Resolved("Cloud Model", ModelSource.PROVIDED),
                useCase(ModelType.DEFAULT),
            )
        }

    @Test
    fun `returns empty string when no active configuration`() =
        runTest {
            activeModelProvider.configuration = null

            assertEquals(
                ModelDisplayNameResult.Resolved(""),
                useCase(ModelType.DEFAULT),
            )
        }

    @Test
    fun `returns decrypt failed branch instead of propagating exception`() =
        runTest {
            activeModelProvider.failure =
                ActiveModelConfigurationDecryptException(ModelType.DEFAULT)

            assertEquals(ModelDisplayNameResult.DecryptFailed, useCase(ModelType.DEFAULT))
        }
}
