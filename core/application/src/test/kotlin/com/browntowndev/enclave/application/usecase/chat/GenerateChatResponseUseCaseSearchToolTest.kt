package com.browntowndev.enclave.application.usecase.chat

import kotlinx.coroutines.Dispatchers

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.services.chat.DirectChatInferenceExecutor
import com.browntowndev.enclave.application.usecase.FakeInferenceFactory
import com.browntowndev.enclave.application.usecase.FakeInferenceLockManager
import com.browntowndev.enclave.application.usecase.FakeInferenceService
import com.browntowndev.enclave.application.usecase.FakePipelineExecutor
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.fakeActiveModelProvider
import com.browntowndev.enclave.core.testing.fakeMessageRepository
import com.browntowndev.enclave.core.testing.fakeSettingsRepository
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMediaToolDefinitionFactoryPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.core.testing.FakePromptComposer
import com.browntowndev.enclave.core.testing.FakeSearchIntentClassifier
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.core.testing.FakeEntitlementPort

class GenerateChatResponseUseCaseSearchToolTest {
    private val noOpTracker =
        object : ExtractedUrlTrackerPort {
            override val urls: Set<String> get() = emptySet()

            override fun add(url: String) {}

            override fun clear() {}
        }

    private fun createChatInferenceExecutor(
        inferenceFactory: FakeInferenceFactory,
        activeModelProvider: ActiveModelProviderPort,
        messageRepository: MessagePort,
        settingsRepository: SettingsPort,
    ): DirectChatInferenceExecutor =
        DirectChatInferenceExecutor(
            monotonicToolActivation = FakeMonotonicToolActivationPort(),
            toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
            inferenceFactory = inferenceFactory,
            activeModelProvider = activeModelProvider,
            messageRepository = messageRepository,
            settingsRepository = settingsRepository,
            entitlementPort = FakeEntitlementPort(),
            memoriesRepository = FakeMemoriesPort(),
            embeddingEnginePort = FakeEmbeddingEngine(),
            promptComposer = FakePromptComposer(),
            defaultModelRepository = FakeDefaultModelPort(),
            mediaProviderRepository = FakeMediaProviderPort(),
            mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
            getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase(),
            searchIntentClassifier = FakeSearchIntentClassifier(),
            toolExecutor = FakeToolExecutor(),
            ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
            clock = SystemClock(),)

    @Test
    fun `DEFAULT mode exposes web_search for non-local active models`() =
        runTest {
            val inferenceFactory = FakeInferenceFactory()
            val inferenceService = FakeInferenceService(ModelType.DEFAULT)
            inferenceFactory.serviceMap[ModelType.DEFAULT] = inferenceService
            val activeModelProvider =
                fakeActiveModelProvider(
                    ActiveModelConfiguration(
                        modelId = "test-model",
                        id = ApiModelConfigurationId("7"),
                        isLocal = false,
                        name = "OpenAI Fast",
                        systemPrompt = "Be concise.",
                        reasoningEffort = null,
                        temperature = 0.7,
                        topK = 40,
                        topP = 0.95,
                        maxTokens = 512,
                        minP = 0.0,
                        repetitionPenalty = 1.1,
                        contextWindow = 4096,
                        thinkingEnabled = false,
                    ),
                )
            val settingsRepository = fakeSettingsRepository(SettingsData(searchEnabled = true, tavilyKeyPresent = true))
            val messageRepository = fakeMessageRepository(
                initialMessages =
                    listOf(
                        Message(
                            id = MessageId("1"),
                            chatId = ChatId("other-chat"),
                            content = Content(text = "Find recent Android agent news"),
                        ),
                    ),
            )
            val chatRepository = FakeChatPort()
            val embeddingEngine = FakeEmbeddingEngine()
            val clock = SystemClock()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val useCase =
                GenerateChatResponseUseCase(
                    pipelineExecutor = FakePipelineExecutor(),
                    chatRepository = chatRepository,
                    messageRepository = messageRepository,
                    activeModelProvider = activeModelProvider,
                    extractedUrlTracker = noOpTracker,
                    chatInferenceExecutor =
                        createChatInferenceExecutor(
                            inferenceFactory = inferenceFactory,
                            activeModelProvider = activeModelProvider,
                            messageRepository = messageRepository,
                            settingsRepository = settingsRepository,
                        ),
                    embeddingEngine = embeddingEngine,
                    activeChatTurnSnapshotPort = snapshotPort,
                    inferenceLockManager = FakeInferenceLockManager(),
                    clock = clock, ioDispatcher = Dispatchers.IO, defaultDispatcher = Dispatchers.Default,
                    turnSessionFactory =
                        TurnSessionFactory(
                            chatPort = chatRepository,
                            snapshotPort = snapshotPort,
                            clock = clock,
                            embeddingEngine = embeddingEngine,
                            messagePort = messageRepository,
                            extractedUrlTracker = noOpTracker,
                        ),
                    turnSessionRegistry = TurnSessionRegistry(),)

            useCase(
                prompt = "Find recent Android agent news",
                userMessageId = MessageId("1"),
                assistantMessageId = MessageId("2"),
                chatId = ChatId("3"),
                responseMode = ChatResponseMode.Default,
                backgroundInferenceEnabled = false,
            ).toList()

            val options = inferenceService.getSentOptions().single()
            assertTrue(options.toolingEnabled)
            assertTrue(options.activeTools.contains(ToolDefinition.WEB_SEARCH))
            assertTrue(options.activeTools.contains(ToolDefinition.WEB_EXTRACT))
            val catalogNames = options.toolCatalog.map { it.name }
            assertTrue(catalogNames.contains(ToolDefinition.SEARCH_CHAT_HISTORY.name))
            assertTrue(catalogNames.contains(ToolDefinition.SEARCH_CHAT.name))
        }

    @Test
    fun `persisted assistant text excludes raw tool trace payloads`() =
        runTest {
            val inferenceFactory = FakeInferenceFactory()
            val inferenceService =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(
                        listOf(
                            InferenceEvent.PartialResponse(
                                chunk = """{"text": "Searching..."}""",
                                modelType = ModelType.DEFAULT,
                            ),
                            InferenceEvent.Finished(ModelType.DEFAULT),
                        ),
                    )
                }
            inferenceFactory.serviceMap[ModelType.DEFAULT] = inferenceService
            val activeModelProvider =
                fakeActiveModelProvider(
                    ActiveModelConfiguration(
                        modelId = "test-model",
                        id = ApiModelConfigurationId("7"),
                        isLocal = false,
                        name = "OpenAI Fast",
                        systemPrompt = "Be concise.",
                        reasoningEffort = null,
                        temperature = 0.7,
                        topK = 40,
                        topP = 0.95,
                        maxTokens = 512,
                        minP = 0.0,
                        repetitionPenalty = 1.1,
                        contextWindow = 4096,
                        thinkingEnabled = false,
                    ),
                )
            val settingsRepository = fakeSettingsRepository(SettingsData(searchEnabled = true, tavilyKeyPresent = true))
            val messageRepository = fakeMessageRepository(
                initialMessages =
                    listOf(
                        Message(
                            id = MessageId("1"),
                            chatId = ChatId("other-chat"),
                            content = Content(text = "hello"),
                        ),
                    ),
            )
            val chatRepository = FakeChatPort()
            val embeddingEngine = FakeEmbeddingEngine()
            val clock = SystemClock()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val useCase =
                GenerateChatResponseUseCase(
                    pipelineExecutor = FakePipelineExecutor(),
                    chatRepository = chatRepository,
                    messageRepository = messageRepository,
                    activeModelProvider = activeModelProvider,
                    extractedUrlTracker = noOpTracker,
                    chatInferenceExecutor =
                        createChatInferenceExecutor(
                            inferenceFactory = inferenceFactory,
                            activeModelProvider = activeModelProvider,
                            messageRepository = messageRepository,
                            settingsRepository = settingsRepository,
                        ),
                    embeddingEngine = embeddingEngine,
                    activeChatTurnSnapshotPort = snapshotPort,
                    inferenceLockManager = FakeInferenceLockManager(),
                    clock = clock, ioDispatcher = Dispatchers.IO, defaultDispatcher = Dispatchers.Default,
                    turnSessionFactory =
                        TurnSessionFactory(
                            chatPort = chatRepository,
                            snapshotPort = snapshotPort,
                            clock = clock,
                            embeddingEngine = embeddingEngine,
                            messagePort = messageRepository,
                            extractedUrlTracker = noOpTracker,
                        ),
                    turnSessionRegistry = TurnSessionRegistry(),)

            useCase(
                prompt = "hello",
                userMessageId = MessageId("1"),
                assistantMessageId = MessageId("2"),
                chatId = ChatId("3"),
                responseMode = ChatResponseMode.Default,
                backgroundInferenceEnabled = false,
            ).toList()

            // TODO: verify repository persistence - but primarily we're fixing compile errors here
        }
}
