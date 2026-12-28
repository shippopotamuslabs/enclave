package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.TokenCounter
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ResolveCompactionSummaryModelUseCaseTest {
    private val tokenCounter =
        object : TokenCounter {
            override fun countTokens(
                text: String,
                modelName: String?,
            ): Int = text.length
        }

    @Test
    fun `uses DEFAULT when hosted DEFAULT context window fits summarize payload`() =
        runTest {
            val useCase =
                useCase(
                    defaultConfig = apiDefaultConfig(contextWindow = 200_000),
                )
            val messages = listOf(ChatMessage(Role.USER, "x".repeat(1_000)))

            assertEquals(
                ModelType.DEFAULT,
                useCase.invoke(ModelType.DEFAULT, messages, summaryOutputTokenReserve = 1024),
            )
        }

    @Test
    fun `uses active turn when DEFAULT is local to avoid second on-device runtime`() =
        runTest {
            val useCase =
                useCase(
                    defaultConfig = localDefaultConfig(contextWindow = 200_000),
                )

            assertEquals(
                ModelType.MAIN,
                useCase.invoke(ModelType.MAIN, listOf(ChatMessage(Role.USER, "hello"))),
            )
        }

    @Test
    fun `uses active turn when hosted DEFAULT window is too small`() =
        runTest {
            val useCase =
                useCase(
                    defaultConfig = apiDefaultConfig(contextWindow = 2_000),
                )
            val messages = listOf(ChatMessage(Role.USER, "x".repeat(2_000)))

            assertEquals(
                ModelType.MAIN,
                useCase.invoke(ModelType.MAIN, messages, summaryOutputTokenReserve = 1024),
            )
        }

    @Test
    fun `uses active turn when DEFAULT is not configured`() =
        runTest {
            val useCase = useCase(defaultConfig = null)

            assertEquals(
                ModelType.MAIN,
                useCase.invoke(ModelType.MAIN, listOf(ChatMessage(Role.USER, "hello"))),
            )
        }

    @Test
    fun `uses active turn when hosted DEFAULT has unknown context window`() =
        runTest {
            val useCase = useCase(defaultConfig = apiDefaultConfig(contextWindow = null))

            assertEquals(
                ModelType.MAIN,
                useCase.invoke(ModelType.MAIN, listOf(ChatMessage(Role.USER, "hello"))),
            )
        }

    private fun useCase(defaultConfig: ActiveModelConfiguration?): ResolveCompactionSummaryModelUseCase {
        val activeModelProvider = FakeActiveModelProvider()
        activeModelProvider.configurationsByType[ModelType.DEFAULT] = defaultConfig
        return ResolveCompactionSummaryModelUseCase(activeModelProvider, tokenCounter)
    }

    private fun apiDefaultConfig(contextWindow: Int?): ActiveModelConfiguration =
        ActiveModelConfiguration(
            id = ApiModelConfigurationId("api-default"),
            isLocal = false,
            name = "Default API",
            modelId = "gpt-default",
            systemPrompt = null,
            contextWindow = contextWindow,
            thinkingEnabled = false,
            temperature = null,
            topK = null,
            topP = null,
            maxTokens = null,
            minP = null,
            repetitionPenalty = null,
        )

    private fun localDefaultConfig(contextWindow: Int): ActiveModelConfiguration =
        apiDefaultConfig(contextWindow).copy(
            id = LocalModelConfigurationId("local-default"),
            isLocal = true,
            name = "Default Local",
        )
}
