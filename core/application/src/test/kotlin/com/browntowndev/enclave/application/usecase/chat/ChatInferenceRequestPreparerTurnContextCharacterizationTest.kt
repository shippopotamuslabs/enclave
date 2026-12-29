package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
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
import com.browntowndev.enclave.domain.model.chat.ResolvedImageTarget
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization pin for the one turn-context behavior ENC-916
 * slice 1 changes structurally: when web and X pre-retrieval both
 * fire, sources merge web-first and the X payload rides separately.
 * Gating, injection, and the X thread/search paths are pinned by the
 * existing preparer suites; the degraded executor-failure path moves
 * verbatim into the contributors. Slice 2 adds pins for the vision
 * NONE sub-branch, in-history image resolution, and media-tool
 * construction, which the preparer suites did not cover.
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
            val preparer =
                buildPreparer(
                    settingsRepository =
                        FakeSettingsPort(
                            initial = SettingsData(
                                searchEnabled = true, tavilyKeyPresent = true, xSearchEnabled = true, xApiKeyPresent = true,
                            ),
                        ),
                    searchIntentClassifier = classifier,
                    toolExecutor = executor,
                )

            val result =
                preparer(
                    prompt = "Find latest breaking news on #AI and OpenAI @sama",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertEquals(
                setOf(ToolDefinition.WEB_SEARCH.name, ToolDefinition.X_SEARCH.name),
                executor.executedRequests.map { it.toolName }.toSet(),
            )
            assertEquals(listOf("web body", "x post body"), result.preRetrievalSources.map { it.content })
            assertEquals(xJson, result.preRetrievalXResultJson)
        }

    @Test
    fun `CHAR-02 image present without vision capability resolves NONE`() =
        runTest {
            val activeModelProvider =
                FakeActiveModelProvider(configuration = fastConfig).apply {
                    configurationsByType[ModelType.VISION] = null
                }
            val messageRepository =
                FakeMessagePort(
                    initial =
                        listOf(
                            Message(
                                id = MessageId("user"),
                                chatId = ChatId("chat"),
                                content = Content(text = ""),
                            ),
                        ),
                ).apply {
                    resolvedImageTarget =
                        ResolvedImageTarget(
                            userMessageId = MessageId("user"),
                            imageUris = listOf("file:///tmp/none.jpg"),
                        )
                }
            val request =
                buildPreparer(
                    activeModelProvider = activeModelProvider,
                    messageRepository = messageRepository,
                )(
                    prompt = "What is in the image?",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            assertTrue(request.options.imageUris.isEmpty())
            assertFalse(
                request.options.toolCatalog
                    .map { it.name }
                    .contains(ToolDefinition.ATTACHED_IMAGE_INSPECT.name),
            )
            assertFalse(
                request.options.activeTools
                    .map { it.name }
                    .contains(ToolDefinition.ATTACHED_IMAGE_INSPECT.name),
            )
            assertFalse(request.prompt.contains("The user attached one or more images."))
        }

    @Test
    fun `CHAR-03 provider-backed media assignments build all media tools`() =
        runTest {
            val providerId = MediaProviderId("media-1")
            val defaultModelRepository =
                FakeDefaultModelPort().apply {
                    seed(
                        listOf(
                            DefaultModelAssignment(modelType = ModelType.IMAGE_GENERATION, mediaProviderId = providerId),
                            DefaultModelAssignment(modelType = ModelType.VIDEO_GENERATION, mediaProviderId = providerId),
                            DefaultModelAssignment(modelType = ModelType.MUSIC_GENERATION, mediaProviderId = providerId),
                        ),
                    )
                }
            val mediaProviderRepository =
                FakeMediaProviderPort(
                    initial =
                        listOf(
                            MediaProviderAsset(
                                id = providerId,
                                displayName = "OpenAI Images",
                                provider = ApiProvider.OPENAI,
                                capability = MediaCapability.IMAGE,
                                credentialAlias = "openai-key",
                            ),
                        ),
                )
            val mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort()
            val request =
                buildPreparer(
                    defaultModelRepository = defaultModelRepository,
                    mediaProviderRepository = mediaProviderRepository,
                    mediaToolDefinitionFactoryPort = mediaToolDefinitionFactoryPort,
                )(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            val catalogNames = request.options.toolCatalog.map { it.name }
            assertTrue(catalogNames.contains(ToolDefinition.GENERATE_IMAGE.name))
            assertTrue(catalogNames.contains(ToolDefinition.GENERATE_VIDEO.name))
            assertTrue(catalogNames.contains(ToolDefinition.GENERATE_MUSIC.name))
            assertEquals(listOf("OPENAI"), mediaToolDefinitionFactoryPort.imageProviderNames)
            assertEquals(listOf("OPENAI"), mediaToolDefinitionFactoryPort.videoProviderNames)
            assertEquals(1, mediaToolDefinitionFactoryPort.musicCallCount)
        }

    @Test
    fun `CHAR-04 local image assignment builds image tool and unsupported video stays absent`() =
        runTest {
            val defaultModelRepository =
                FakeDefaultModelPort().apply {
                    seed(
                        listOf(
                            DefaultModelAssignment(
                                modelType = ModelType.IMAGE_GENERATION,
                                localConfigId = LocalModelConfigurationId("local-image"),
                            ),
                            DefaultModelAssignment(
                                modelType = ModelType.VIDEO_GENERATION,
                                mediaProviderId = MediaProviderId("missing-provider"),
                            ),
                        ),
                    )
                }
            val mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort()
            val request =
                buildPreparer(
                    defaultModelRepository = defaultModelRepository,
                    mediaToolDefinitionFactoryPort = mediaToolDefinitionFactoryPort,
                )(
                    prompt = "Hello",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                )

            val catalogNames = request.options.toolCatalog.map { it.name }
            assertTrue(catalogNames.contains(ToolDefinition.GENERATE_IMAGE.name))
            assertFalse(catalogNames.contains(ToolDefinition.GENERATE_VIDEO.name))
            assertEquals(listOf<String?>(null), mediaToolDefinitionFactoryPort.imageProviderNames)
            assertTrue(mediaToolDefinitionFactoryPort.videoProviderNames.isEmpty())
        }

    @Test
    fun `CHAR-05 current message image resolves from turn snapshot without repository reads`() =
        runTest {
            val currentUser =
                Message(
                    id = MessageId("user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "look", imageUris = listOf("file:///current.jpg")),
                    role = Role.USER,
                )
            val messageRepository =
                FakeMessagePort().apply {
                    getMessageByIdFailure = IllegalStateException("must not be called")
                    resolvedImageTarget = null
                }
            val request =
                buildPreparer(
                    activeModelProvider = FakeActiveModelProvider(configuration = fastConfig.copy(isMultimodal = true)),
                    messageRepository = messageRepository,
                )(
                    prompt = "What is in the image?",
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                    modelType = ModelType.DEFAULT,
                    historyMessages = listOf(currentUser),
                )

            assertEquals(listOf("file:///current.jpg"), request.options.imageUris)
        }

    private fun buildPreparer(
        activeModelProvider: FakeActiveModelProvider = FakeActiveModelProvider(configuration = fastConfig),
        messageRepository: FakeMessagePort =
            FakeMessagePort(
                initial =
                    listOf(
                        Message(
                            id = MessageId("user"),
                            chatId = ChatId("chat"),
                            content = Content(text = ""),
                        ),
                    ),
            ),
        settingsRepository: FakeSettingsPort = FakeSettingsPort(),
        defaultModelRepository: FakeDefaultModelPort = FakeDefaultModelPort(),
        mediaProviderRepository: FakeMediaProviderPort = FakeMediaProviderPort(),
        mediaToolDefinitionFactoryPort: FakeMediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
        searchIntentClassifier: SearchIntentClassifierPort = DummySearchIntentClassifier,
        toolExecutor: ToolExecutorPort = DummyToolExecutor,
    ): ChatInferenceRequestPreparer {
        val toolArgumentsCodecPort = FakeToolArgumentsCodecPort()
        val memoriesRepository = FakeMemoriesPort()
        val turnContextDependencies =
            TurnContextDependencies(
                memoriesRepository = memoriesRepository,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                toolExecutor = toolExecutor,
                searchIntentClassifier = searchIntentClassifier,
                activeModelProvider = activeModelProvider,
                messageRepository = messageRepository,
                defaultModelRepository = defaultModelRepository,
                mediaProviderRepository = mediaProviderRepository,
                mediaToolDefinitionFactoryPort = mediaToolDefinitionFactoryPort,
                getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase(),
            )
        return ChatInferenceRequestPreparer(
            turnContextDependencies = turnContextDependencies,
            monotonicToolActivation = FakeMonotonicToolActivationPort(),
            settingsRepository = settingsRepository,
            entitlementPort = FakeEntitlementPort(),
            cacEffectiveEndpointPort = FakeCacEffectiveEndpointPort(),
            embeddingEnginePort = FakeEmbeddingEngine(),
            promptComposer = FakePromptComposer(),
            searchIntentClassifier = searchIntentClassifier,
            turnContextContributors =
                TurnContextContributors.defaults(dependencies = turnContextDependencies),
            clock = SystemClock(),
        )
    }
}
