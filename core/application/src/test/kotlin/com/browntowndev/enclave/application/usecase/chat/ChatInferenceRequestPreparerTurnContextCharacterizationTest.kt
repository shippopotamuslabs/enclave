package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMediaToolDefinitionFactoryPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.core.testing.FakePromptComposer
import com.browntowndev.enclave.core.testing.FakeSearchIntentClassifier
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization pin for the one turn-context behavior ENC-916
 * slice 1 changes structurally: when web and X pre-retrieval both
 * fire, sources merge web-first and the X payload rides separately.
 * Gating, injection, and the X thread/search paths are pinned by the
 * existing preparer suites; the degraded executor-failure path moves
 * verbatim into the contributors.
 */
@Tag("characterization")
class ChatInferenceRequestPreparerTurnContextCharacterizationTest {
    private val fastConfig =
        ActiveModelConfiguration(
            modelId = "test-model", id = LocalModelConfigurationId("fast-text"), isLocal = true, name = "Fast",
            systemPrompt = "Be concise.", temperature = 0.7, topK = 40, topP = 0.95, maxTokens = 512,
            minP = 0.0, repetitionPenalty = 1.1, contextWindow = 4096, thinkingEnabled = false,
        )

    @Test
    fun `CHAR-01 web and X pre-retrieval both fire and sources merge web-first`() =
        runTest {
            val webJson =
                """{"results":[{"title":"WebTitle","url":"https://example.com/web","content":"web body"}]}"""
            val xJson =
                """[{"id":"1","text":"x post body","url":"https://x.com/u/status/1","user_name":"poster"}]"""
            val executor =
                FakeToolExecutor().apply {
                    behavior = { request ->
                        ToolExecutionResult(
                            toolName = request.toolName,
                            resultJson =
                                when (request.toolName) {
                                    ToolDefinition.WEB_SEARCH.name -> webJson
                                    ToolDefinition.X_SEARCH.name -> xJson
                                    else -> "{}"
                                },
                        )
                    }
                }
            val classifier =
                FakeSearchIntentClassifier().apply {
                    requiresSearchResult = true
                    probability = 0.9f
                }
            val toolArgumentsCodecPort = FakeToolArgumentsCodecPort()
            val memoriesRepository = FakeMemoriesPort()
            val preparer =
                ChatInferenceRequestPreparer(
                    monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    activeModelProvider = FakeActiveModelProvider(configuration = fastConfig),
                    settingsRepository = FakeSettingsPort(
                        initial = SettingsData(
                            searchEnabled = true, tavilyKeyPresent = true, xSearchEnabled = true, xApiKeyPresent = true,
                        ),
                    ),
                    entitlementPort = FakeEntitlementPort(),
                    messageRepository = FakeMessagePort(
                        initial = listOf(Message(id = MessageId("user"), chatId = ChatId("chat"), content = Content(text = ""))),
                    ),
                    embeddingEnginePort = FakeEmbeddingEngine(),
                    promptComposer = FakePromptComposer(),
                    defaultModelRepository = FakeDefaultModelPort(),
                    mediaProviderRepository = FakeMediaProviderPort(),
                    mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
                    getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase(),
                    searchIntentClassifier = classifier,
                    turnContextContributors =
                        TurnContextContributors.defaults(
                            memoriesRepository = memoriesRepository,
                            toolArgumentsCodecPort = toolArgumentsCodecPort,
                            toolExecutor = executor,
                            searchIntentClassifier = classifier,
                        ),
                    clock = SystemClock(),
                )

            val result =
                preparer(
                    prompt = "Find latest breaking news on #AI and OpenAI @sama",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.FAST,
                )

            assertEquals(
                setOf(ToolDefinition.WEB_SEARCH.name, ToolDefinition.X_SEARCH.name),
                executor.executedRequests.map { it.toolName }.toSet(),
            )
            assertEquals(listOf("web body", "x post body"), result.preRetrievalSources.map { it.content })
            assertEquals(xJson, result.preRetrievalXResultJson)
        }
}
