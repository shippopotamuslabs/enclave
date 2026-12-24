package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineState
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CouncilPipelinePromptBuilderTest {
    @Test
    fun `final step reads the DEFAULT slot system prompt as the user system prompt`() =
        runTest {
            val activeModelProvider = FakeActiveModelProvider()
            activeModelProvider.configurationsByType[ModelType.DEFAULT] =
                config(
                    id = "default-api",
                    systemPrompt = "DEFAULT-USER-SYSTEM-PROMPT",
                )
            activeModelProvider.configurationsByType[ModelType.FINAL_SYNTHESIS] =
                config(
                    id = "final-api",
                    systemPrompt = "FINAL-SYSTEM-PROMPT",
                )
            val state =
                PipelineState(
                    chatId = "chat-1",
                    currentStep = PipelineStep.FINAL,
                    userMessage = "hello council",
                    stepOutputs =
                        mapOf(PipelineStep.SYNTHESIS to "synthesized candidate answer"),
                    startTimeMs = 0L,
                )

            val prompt = CouncilPipelinePromptBuilder.buildPromptForStep(state, activeModelProvider)

            assertTrue(prompt.contains("USER_SYSTEM_PROMPT:\nDEFAULT-USER-SYSTEM-PROMPT")) {
                "FINAL prompt must carry the DEFAULT slot system prompt, was: $prompt"
            }
            assertTrue(ModelType.DEFAULT in activeModelProvider.requestedModelTypes) {
                "Builder must request the DEFAULT configuration, requested: ${activeModelProvider.requestedModelTypes}"
            }
        }

    private fun config(
        id: String,
        systemPrompt: String,
    ): ActiveModelConfiguration =
        ActiveModelConfiguration(
            id = ApiModelConfigurationId(id),
            isLocal = false,
            name = id,
            modelId = id,
            systemPrompt = systemPrompt,
            temperature = 0.7,
            topK = 40,
            topP = 0.95,
            maxTokens = 512,
            minP = 0.0,
            repetitionPenalty = 1.1,
            contextWindow = 200_000,
            thinkingEnabled = false,
            isMultimodal = false,
        )
}
