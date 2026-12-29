package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.application.usecase.chat.DummyToolExecutor
import com.browntowndev.enclave.application.usecase.chat.PreparedChatInferenceRequest
import com.browntowndev.enclave.application.usecase.chat.TurnContextContributors
import com.browntowndev.enclave.application.usecase.chat.TurnContextDependencies
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMediaToolDefinitionFactoryPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.fakeActiveModelProvider
import com.browntowndev.enclave.core.testing.fakeMessageRepository
import com.browntowndev.enclave.core.testing.fakeSettingsRepository
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1342: turn preparation must never consume a transient
 * [EntitlementState.Checking] read to pick (and pin) a document path.
 * Entitled routes CAC; a settled Error routes docgen and may pin.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Enc1342DocumentRoutingRaceTest {
    private fun apiModelConfig(): ActiveModelConfiguration =
        ActiveModelConfiguration(
            id = ApiModelConfigurationId("api-model"),
            isLocal = false,
            name = "API Model",
            modelId = "test-model",
            systemPrompt = "Be concise.",
            reasoningEffort = null,
            temperature = 0.7,
            topK = 40,
            topP = 0.95,
            maxTokens = 512,
            minP = 0.0,
            repetitionPenalty = 1.0,
            contextWindow = 8192,
            thinkingEnabled = false,
            isMultimodal = false,
        )

    private fun localModelConfig(): ActiveModelConfiguration =
        ActiveModelConfiguration(
            id = LocalModelConfigurationId("local-model"),
            isLocal = true,
            name = "Local Model",
            modelId = "local-test-model",
            systemPrompt = "Be concise.",
            reasoningEffort = null,
            temperature = 0.7,
            topK = 40,
            topP = 0.95,
            maxTokens = 512,
            minP = 0.0,
            repetitionPenalty = 1.0,
            contextWindow = 8192,
            thinkingEnabled = false,
            isMultimodal = false,
            localModelFormat = ModelFileFormat.GGUF,
        )

    private fun preparer(
        entitlementPort: FakeEntitlementPort,
        monotonic: FakeMonotonicToolActivationPort,
        config: ActiveModelConfiguration = apiModelConfig(),
    ): ChatInferenceRequestPreparer {
        val dependencies =
            TurnContextDependencies(
                memoriesRepository = FakeMemoriesPort(),
                toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
                toolExecutor = DummyToolExecutor,
                searchIntentClassifier = com.browntowndev.enclave.application.usecase.chat.DummySearchIntentClassifier,
                activeModelProvider = fakeActiveModelProvider(fastConfig = config),
                messageRepository =
                    fakeMessageRepository(
                        initialMessages =
                            listOf(
                                Message(
                                    id = MessageId("user"),
                                    chatId = ChatId("chat-1"),
                                    content = Content(text = ""),
                                ),
                            ),
                    ),
                defaultModelRepository = FakeDefaultModelPort(),
                mediaProviderRepository = FakeMediaProviderPort(),
                mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
                getProviderCapabilitiesUseCase =
                    com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase(),
            )
        return ChatInferenceRequestPreparer(
            turnContextDependencies = dependencies,
            settingsRepository = fakeSettingsRepository(
                com.browntowndev.enclave.application.port.repository.SettingsData(),
            ),
            cacEffectiveEndpointPort =
                FakeCacEffectiveEndpointPort(endpointUrl = "https://daemon.example.com/mcp"),
            entitlementPort = entitlementPort,
            embeddingEnginePort = FakeEmbeddingEngine(),
            promptComposer = SearchToolPromptComposer(),
            searchIntentClassifier = com.browntowndev.enclave.application.usecase.chat.DummySearchIntentClassifier,
            monotonicToolActivation = monotonic,
            turnContextContributors = TurnContextContributors.defaults(dependencies = dependencies),
            clock = SystemClock(),
        )
    }

    private suspend fun prepare(
        preparer: ChatInferenceRequestPreparer,
        prompt: String,
    ): PreparedChatInferenceRequest =
        preparer(
            prompt = prompt,
            chatId = ChatId("chat-1"),
            userMessageId = MessageId("user"),
            assistantMessageId = MessageId("assistant"),
            modelType = ModelType.DEFAULT,
        )

    private fun catalogNames(result: PreparedChatInferenceRequest): Set<String> =
        result.options.toolCatalog.map { it.name }.toSet()

    @Test
    fun `entitled reachable turn routes the cac document path`() =
        runTest {
            val monotonic = FakeMonotonicToolActivationPort()
            val result =
                prepare(
                    preparer(FakeEntitlementPort(EntitlementState.Entitled()), monotonic),
                    "export this conversation as a markdown artifact",
                )

            val names = catalogNames(result)
            assertTrue(names.contains(ToolDefinition.START_CODING_SESSION.name))
            assertFalse(names.contains(ToolDefinition.START_ARTIFACT.name))
        }

    @Test
    fun `error turn routes docgen and may pin the artifact path`() =
        runTest {
            val monotonic = FakeMonotonicToolActivationPort()
            val result =
                prepare(
                    preparer(FakeEntitlementPort(EntitlementState.Error), monotonic),
                    "export this conversation as a markdown artifact",
                )

            val names = catalogNames(result)
            assertTrue(names.contains(ToolDefinition.START_ARTIFACT.name))
            assertFalse(names.contains(ToolDefinition.START_CODING_SESSION.name))
            assertTrue(
                monotonic.activatedNames(ChatId("chat-1")).contains(ToolDefinition.START_ARTIFACT.name),
            )
        }

    @Test
    fun `local model keeps the docgen path even when entitled and reachable`() =
        runTest {
            val result =
                prepare(
                    preparer(
                        FakeEntitlementPort(EntitlementState.Entitled()),
                        FakeMonotonicToolActivationPort(),
                        config = localModelConfig(),
                    ),
                    "export this conversation as a markdown artifact",
                )

            val names = catalogNames(result)
            assertTrue(names.contains(ToolDefinition.START_ARTIFACT.name))
            assertFalse(names.contains(ToolDefinition.START_CODING_SESSION.name))
        }

    @Test
    fun `checking turn takes no routing decision until the state settles entitled`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Checking)
            val monotonic = FakeMonotonicToolActivationPort()
            val pending =
                async {
                    prepare(
                        preparer(entitlementPort, monotonic),
                        "export this conversation as a markdown artifact",
                    )
                }
            runCurrent()

            assertFalse(pending.isCompleted, "turn must not decide from a transient Checking state")
            assertEquals(emptySet<String>(), monotonic.activatedNames(ChatId("chat-1")))

            entitlementPort.setEntitlementState(EntitlementState.Entitled())
            advanceUntilIdle()
            val names = catalogNames(pending.await())

            assertTrue(names.contains(ToolDefinition.START_CODING_SESSION.name))
            assertFalse(names.contains(ToolDefinition.START_ARTIFACT.name))
        }

    @Test
    fun `checking turn settles to error and routes docgen without a premature pin`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Checking)
            val monotonic = FakeMonotonicToolActivationPort()
            val pending =
                async {
                    prepare(
                        preparer(entitlementPort, monotonic),
                        "export this conversation as a markdown artifact",
                    )
                }
            runCurrent()

            assertFalse(pending.isCompleted)
            assertEquals(emptySet<String>(), monotonic.activatedNames(ChatId("chat-1")))

            entitlementPort.setEntitlementState(EntitlementState.Error)
            advanceUntilIdle()
            val names = catalogNames(pending.await())

            assertTrue(names.contains(ToolDefinition.START_ARTIFACT.name))
            assertFalse(names.contains(ToolDefinition.START_CODING_SESSION.name))
            assertTrue(
                monotonic.activatedNames(ChatId("chat-1")).contains(ToolDefinition.START_ARTIFACT.name),
            )
        }
}
