package com.browntowndev.enclave.application.services.chat

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.usecase.FakeInferenceFactory
import com.browntowndev.enclave.application.usecase.FakeInferenceService
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.fakeActiveModelProvider
import com.browntowndev.enclave.core.testing.fakeMessageRepository
import com.browntowndev.enclave.core.testing.fakeSettingsRepository
import com.browntowndev.enclave.core.testing.FatalTestError
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeLlmInferencePort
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
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.core.testing.FakeEntitlementPort

class DirectChatInferenceExecutorTest {
    private lateinit var activeModelProvider: FakeActiveModelProvider
    private lateinit var messageRepository: FakeMessagePort
    private lateinit var settingsRepository: FakeSettingsPort
    private lateinit var memoriesRepository: FakeMemoriesPort
    private lateinit var embeddingEnginePort: FakeEmbeddingEngine
    private lateinit var promptComposer: FakePromptComposer
    private lateinit var defaultModelRepository: FakeDefaultModelPort
    private lateinit var mediaProviderRepository: FakeMediaProviderPort
    private lateinit var mediaToolDefinitionFactoryPort: FakeMediaToolDefinitionFactoryPort
    private lateinit var getProviderCapabilitiesUseCase: GetProviderCapabilitiesUseCase
    private lateinit var inferenceService: FakeLlmInferencePort
    private lateinit var inferenceFactory: FakeInferenceFactory
    private lateinit var executor: DirectChatInferenceExecutor

    @BeforeEach
    fun setup() {
        inferenceFactory = FakeInferenceFactory()
        inferenceService = FakeLlmInferencePort()
        inferenceFactory.serviceMap[ModelType.DEFAULT] = inferenceService
        inferenceFactory.serviceMap[ModelType.VISION] = inferenceService
        activeModelProvider = FakeActiveModelProvider(configuration = null)
        messageRepository = FakeMessagePort()
        settingsRepository = FakeSettingsPort()
        memoriesRepository = FakeMemoriesPort()
        embeddingEnginePort = FakeEmbeddingEngine()
        promptComposer = FakePromptComposer().apply { resultOverride = "" }
        defaultModelRepository = FakeDefaultModelPort()
        mediaProviderRepository = FakeMediaProviderPort()
        getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase()
        mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort()

        executor =
            DirectChatInferenceExecutor(
                monotonicToolActivation = FakeMonotonicToolActivationPort(),
                toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
                inferenceFactory = inferenceFactory,
                activeModelProvider = activeModelProvider,
                messageRepository = messageRepository,
                settingsRepository = settingsRepository,
                entitlementPort = FakeEntitlementPort(),
                memoriesRepository = memoriesRepository,
                embeddingEnginePort = embeddingEnginePort,
                promptComposer = promptComposer,
                defaultModelRepository = defaultModelRepository,
                mediaProviderRepository = mediaProviderRepository,
                mediaToolDefinitionFactoryPort = mediaToolDefinitionFactoryPort,
                getProviderCapabilitiesUseCase = getProviderCapabilitiesUseCase,
                searchIntentClassifier = FakeSearchIntentClassifier(),
                toolExecutor = FakeToolExecutor(),
                ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
                clock = SystemClock(),)
    }

    private fun createExecutor(
        inferenceFactory: FakeInferenceFactory,
        activeModelProvider: ActiveModelProviderPort = fakeActiveModelProvider(fastConfig = fastConfig(), visionConfig = fastConfig()),
        messageRepository: MessagePort = fakeMessageRepository(initialMessages = emptyList()),
        settingsRepository: SettingsPort = fakeSettingsRepository(),
        entitlementPort: FakeEntitlementPort = FakeEntitlementPort(),
    ): DirectChatInferenceExecutor =
        DirectChatInferenceExecutor(
            monotonicToolActivation = FakeMonotonicToolActivationPort(),
            toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
            inferenceFactory = inferenceFactory,
            activeModelProvider = activeModelProvider,
            messageRepository = messageRepository,
            settingsRepository = settingsRepository,
            entitlementPort = entitlementPort,
            memoriesRepository = memoriesRepository,
            embeddingEnginePort = embeddingEnginePort,
            promptComposer = promptComposer,
            defaultModelRepository = defaultModelRepository,
            mediaProviderRepository = mediaProviderRepository,
            mediaToolDefinitionFactoryPort = mediaToolDefinitionFactoryPort,
            getProviderCapabilitiesUseCase = getProviderCapabilitiesUseCase,
            searchIntentClassifier = FakeSearchIntentClassifier(),
            toolExecutor = FakeToolExecutor(),
            ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
            clock = SystemClock(),)

    @Test
    fun `execute delegates search intent classification to injected classifier when search enabled`() =
        runTest {
            val classifier =
                FakeSearchIntentClassifier().apply {
                    probability = 0.9f
                    requiresSearchResult = true
                }

            val factory = FakeInferenceFactory()
            factory.serviceMap[ModelType.DEFAULT] =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(listOf(InferenceEvent.Finished(ModelType.DEFAULT)))
                }

            val executor =
                DirectChatInferenceExecutor(
                    monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
                    inferenceFactory = factory,
                    activeModelProvider = activeModelProvider,
                    messageRepository = messageRepository,
                    settingsRepository = fakeSettingsRepository(SettingsData(searchEnabled = true, tavilyKeyPresent = true)),
                    entitlementPort = FakeEntitlementPort(),
                    memoriesRepository = memoriesRepository,
                    embeddingEnginePort =
                        FakeEmbeddingEngine().apply {
                            uniformEmbedding = FloatArray(384) { 0.1f }
                        },
                    promptComposer = promptComposer,
                    defaultModelRepository = defaultModelRepository,
                    mediaProviderRepository = mediaProviderRepository,
                    mediaToolDefinitionFactoryPort = mediaToolDefinitionFactoryPort,
                    getProviderCapabilitiesUseCase = getProviderCapabilitiesUseCase,
                    searchIntentClassifier = classifier,
                    toolExecutor = FakeToolExecutor(),
                    ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
                    clock = SystemClock(),)

            executor
                .execute(
                    prompt = "What are future proof sectors for software engineers?",
                    userMessageId = MessageId("u1"),
                    assistantMessageId = MessageId("a1"),
                    chatId = ChatId("c1"),
                    userHasImage = false,
                    modelType = ModelType.DEFAULT,
                    backgroundInferenceEnabled = false,
                ).toList()

            assertTrue(classifier.probabilityCallCount >= 1)
            assertTrue(classifier.requiresSearchCallCount >= 1)
        }

    @Test
    fun `execute emits EngineLoading for InferenceEvent EngineLoading`() =
        runTest {
            val factory = FakeInferenceFactory()
            val service =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(listOf(InferenceEvent.EngineLoading(ModelType.DEFAULT)))
                }
            factory.serviceMap[ModelType.DEFAULT] = service

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "hello",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            assertTrue(states.any { it is MessageGenerationState.EngineLoading })
        }

    @Test
    fun `execute emits GeneratingText for PartialResponse`() =
        runTest {
            val factory = FakeInferenceFactory()
            val service =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(
                        listOf(
                            InferenceEvent.PartialResponse("Hello ", ModelType.DEFAULT),
                            InferenceEvent.Finished(ModelType.DEFAULT),
                        ),
                    )
                }
            factory.serviceMap[ModelType.DEFAULT] = service

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "hi",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            val generatingStates = states.filterIsInstance<MessageGenerationState.GeneratingText>()
            assertEquals(1, generatingStates.size)
            assertEquals("Hello ", generatingStates.first().textDelta)
        }

    @Test
    fun `execute emits ThinkingLive for Thinking event`() =
        runTest {
            val factory = FakeInferenceFactory()
            val service =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(
                        listOf(
                            InferenceEvent.Thinking("hmm...", ModelType.DEFAULT),
                            InferenceEvent.Finished(ModelType.DEFAULT),
                        ),
                    )
                }
            factory.serviceMap[ModelType.DEFAULT] = service

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "think",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            val thinkingStates = states.filterIsInstance<MessageGenerationState.ThinkingLive>()
            assertEquals(1, thinkingStates.size)
            assertEquals("hmm...", thinkingStates.first().thinkingChunk)
        }

    @Test
    fun `execute emits Finished for InferenceEvent Finished`() =
        runTest {
            val factory = FakeInferenceFactory()
            val service =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(listOf(InferenceEvent.Finished(ModelType.DEFAULT)))
                }
            factory.serviceMap[ModelType.DEFAULT] = service

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "hi",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            assertTrue(states.any { it is MessageGenerationState.Finished })
        }

    @Test
    fun `execute emits Blocked for SafetyBlocked event`() =
        runTest {
            val factory = FakeInferenceFactory()
            val service =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(listOf(InferenceEvent.SafetyBlocked("harmful", ModelType.DEFAULT)))
                }
            factory.serviceMap[ModelType.DEFAULT] = service

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "bad",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            val blocked = states.filterIsInstance<MessageGenerationState.Blocked>()
            assertEquals(1, blocked.size)
            assertEquals("harmful", blocked.first().reason)
        }

    @Test
    fun `execute emits Failed for Error event`() =
        runTest {
            val factory = FakeInferenceFactory()
            val error = RuntimeException("model error")
            val service =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(listOf(InferenceEvent.Error(error, ModelType.DEFAULT)))
                }
            factory.serviceMap[ModelType.DEFAULT] = service

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "hi",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            val failed = states.filterIsInstance<MessageGenerationState.Failed>()
            assertEquals(1, failed.size)
            assertEquals("model error", failed.first().error?.message)
        }

    @Test
    fun `execute emits Processing when userHasImage is true`() =
        runTest {
            val factory = FakeInferenceFactory()
            val service =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(listOf(InferenceEvent.Finished(ModelType.DEFAULT)))
                }
            factory.serviceMap[ModelType.DEFAULT] = service

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "look at this",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = true,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            val processing = states.filterIsInstance<MessageGenerationState.Processing>()
            assertTrue(processing.isNotEmpty(), "Should emit Processing state when userHasImage=true")
            assertEquals(ModelType.DEFAULT, processing.first().modelType)
        }

    @Test
    fun `execute handles InferenceBusyException`() =
        runTest {
            val factory = FakeInferenceFactory()
            factory.exceptionToThrow = InferenceBusyException()

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "hi",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            val failed = states.filterIsInstance<MessageGenerationState.Failed>()
            assertEquals(1, failed.size)
            assertTrue(failed.first().error is InferenceBusyException)
        }

    @Test
    fun `execute handles IllegalStateException`() =
        runTest {
            val factory = FakeInferenceFactory()
            factory.exceptionToThrow = IllegalStateException("no model loaded")

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "hi",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            val failed = states.filterIsInstance<MessageGenerationState.Failed>()
            assertEquals(1, failed.size)
            assertTrue(failed.first().error is IllegalStateException)
        }

    @Test
    fun `execute handles InferenceIOException`() =
        runTest {
            val factory = FakeInferenceFactory()
            factory.exceptionToThrow =
                com.browntowndev.enclave.domain.model.error
                    .InferenceIOException("disk error")

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "hi",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            val failed = states.filterIsInstance<MessageGenerationState.Failed>()
            assertEquals(1, failed.size)
            assertTrue(failed.first().error is com.browntowndev.enclave.domain.model.error.InferenceIOException)
        }

    @Test
    fun `execute handles generic exception as failed state`() =
        runTest {
            val factory = FakeInferenceFactory()
            val exception = RuntimeException("unexpected")
            factory.exceptionToThrow = exception

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "hi",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            val failed = states.filterIsInstance<MessageGenerationState.Failed>()
            assertEquals(1, failed.size)
            assertSame(exception, failed.first().error)
        }

    @Test
    fun `execute propagates Error unchanged without emitting Failed`() =
        runTest {
            val factory = FakeInferenceFactory()
            val error = FatalTestError(1)
            factory.exceptionToThrow = error

            val executor = createExecutor(factory)
            val states = mutableListOf<MessageGenerationState>()
            val thrown =
                assertThrows<FatalTestError> {
                    executor
                        .execute(
                            prompt = "hi",
                            userMessageId = MessageId("u1"),
                            assistantMessageId = MessageId("a1"),
                            chatId = ChatId("c1"),
                            userHasImage = false,
                            modelType = ModelType.DEFAULT,
                            backgroundInferenceEnabled = false,
                        ).toList(states)
                }

            assertSame(error, thrown)
            assertTrue(states.filterIsInstance<MessageGenerationState.Failed>().isEmpty())
        }

    @Test
    fun `executeWithOverride propagates Error unchanged without emitting Failed`() =
        runTest {
            val factory = FakeInferenceFactory()
            val error = FatalTestError(2)
            factory.exceptionToThrow = error

            val executor = createExecutor(factory)
            val states = mutableListOf<MessageGenerationState>()
            val thrown =
                assertThrows<FatalTestError> {
                    executor
                        .executeWithOverride(
                            prompt = "hi",
                            userMessageId = MessageId("u1"),
                            assistantMessageId = MessageId("a1"),
                            chatId = ChatId("c1"),
                            userHasImage = false,
                            modelOverride =
                                com.browntowndev.enclave.domain.model.chat.ChatModelOverride.Local(
                                    LocalModelConfigurationId("fast"),
                                    "Fast",
                                ),
                            resolvedConfiguration = fastConfig(),
                            backgroundInferenceEnabled = false,
                        ).toList(states)
                }

            assertSame(error, thrown)
            assertTrue(states.filterIsInstance<MessageGenerationState.Failed>().isEmpty())
        }

    @Test
    fun `executeWithOverride dispatches Provided config through provided factory path`() =
        runTest {
            val factory = FakeInferenceFactory()
            factory.serviceToReturn = FakeLlmInferencePort()
            val executor = createExecutor(factory)
            val providedId =
                com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId("openai/gpt-5")
            val providedConfig =
                ActiveModelConfiguration(
                    id = providedId,
                    isLocal = false,
                    isProvided = true,
                    name = "OpenAI: GPT-5",
                    modelId = "openai/gpt-5",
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

            val states =
                executor
                    .executeWithOverride(
                        prompt = "hi",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelOverride =
                            com.browntowndev.enclave.domain.model.chat.ChatModelOverride.Provided(
                                configId = providedId,
                                displayName = "OpenAI: GPT-5",
                            ),
                        resolvedConfiguration = providedConfig,
                        backgroundInferenceEnabled = false,
                    ).toList()

            assertEquals(listOf(providedId), factory.resolvedProvidedConfigIds)
            assertTrue(states.filterIsInstance<MessageGenerationState.Failed>().isEmpty())
        }

    @Test
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun `execute propagates CancellationException without emitting Failed`() =
        runTest {
            val factory = FakeInferenceFactory()
            factory.exceptionToThrow = CancellationException("cancelled")

            val executor = createExecutor(factory)
            val states = mutableListOf<MessageGenerationState>()
            val deferred =
                async {
                    executor
                        .execute(
                            prompt = "hi",
                            userMessageId = MessageId("u1"),
                            assistantMessageId = MessageId("a1"),
                            chatId = ChatId("c1"),
                            userHasImage = false,
                            modelType = ModelType.DEFAULT,
                            backgroundInferenceEnabled = false,
                        ).toList(states)
                }
            deferred.join()

            val completionException = deferred.getCompletionExceptionOrNull()
            assertTrue(
                completionException is CancellationException,
                "isCancelled=${deferred.isCancelled} completionException=$completionException",
            )
            assertTrue(states.filterIsInstance<MessageGenerationState.Failed>().isEmpty())
        }

    @Test
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun `execute propagates CancellationException from history rehydration without emitting Failed or prompting`() =
        runTest {
            val factory = FakeInferenceFactory()
            val inferenceService = FakeLlmInferencePort()
            factory.serviceMap[ModelType.DEFAULT] = inferenceService
            val messages =
                FakeMessagePort().apply {
                    getChatSummaryFailure = CancellationException("rehydration cancelled")
                }
            val executor = createExecutor(factory, messageRepository = messages)
            val states = mutableListOf<MessageGenerationState>()
            val deferred =
                async {
                    executor
                        .execute(
                            prompt = "hi",
                            userMessageId = MessageId("u1"),
                            assistantMessageId = MessageId("a1"),
                            chatId = ChatId("c1"),
                            userHasImage = false,
                            modelType = ModelType.DEFAULT,
                            backgroundInferenceEnabled = false,
                        ).toList(states)
                }
            deferred.join()

            val completionException = deferred.getCompletionExceptionOrNull()
            assertTrue(
                completionException is CancellationException,
                "isCancelled=${deferred.isCancelled} completionException=$completionException",
            )
            assertTrue(states.filterIsInstance<MessageGenerationState.Failed>().isEmpty())
            assertTrue(inferenceService.recordedPrompts.isEmpty())
        }

    @Test
    fun `stop is a no-op`() {
        val factory = FakeInferenceFactory()
        val executor = createExecutor(factory)
        // Stopping an idle executor is a no-op and must not throw.
        assertDoesNotThrow { executor.stop() }
    }

    @Test
    fun `execute emits WebSearchSourcesAttached for WebSearchResults`() =
        runTest {
            val factory = FakeInferenceFactory()
            val sources =
                listOf(
                    com.browntowndev.enclave.domain.model.chat.WebSearchSource(
                        messageId =
                            com.browntowndev.enclave.domain.model.chat
                                .MessageId("u1"),
                        title = "Example",
                        url = "https://example.com",
                        content = "Content",
                    ),
                )
            val service =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(
                        listOf(
                            InferenceEvent.WebSearchResults(sources, ModelType.DEFAULT),
                            InferenceEvent.Finished(ModelType.DEFAULT),
                        ),
                    )
                }
            factory.serviceMap[ModelType.DEFAULT] = service

            val executor = createExecutor(factory)
            val states =
                executor
                    .execute(
                        prompt = "search this",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            val tavilyStates = states.filterIsInstance<MessageGenerationState.WebSearchSourcesAttached>()
            assertEquals(1, tavilyStates.size)
            assertEquals(sources, tavilyStates.first().sources)
        }

    @Test
    fun `emits failed state with decrypt message when active model cannot be read`() =
        runTest {
            val decryptError = ActiveModelConfigurationDecryptException(ModelType.DEFAULT)
            activeModelProvider.failure = decryptError

            val states =
                executor
                    .execute(
                        prompt = "hello",
                        userMessageId = MessageId("u1"),
                        assistantMessageId = MessageId("a1"),
                        chatId = ChatId("c1"),
                        userHasImage = false,
                        modelType = ModelType.DEFAULT,
                        backgroundInferenceEnabled = false,
                    ).toList()

            val failed = states.filterIsInstance<MessageGenerationState.Failed>().single()
            assertTrue(failed.error is ActiveModelConfigurationDecryptException)
            assertEquals("Failed to decrypt model configuration", failed.error.message)
        }

    @Test
    fun `entitlement required inference failure reports to entitlement port`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Entitled(), isAuthenticated = { true })
            val throwingFactory =
                FakeInferenceFactory().apply {
                    serviceMap[ModelType.DEFAULT] =
                        FakeLlmInferencePort().apply {
                            promptFlowOverride =
                                kotlinx.coroutines.flow.flow {
                                    throw ProvidedInferenceException.EntitlementRequired("entitlement_required")
                                }
                        }
                }
            val localExecutor = createExecutor(inferenceFactory = throwingFactory, entitlementPort = entitlementPort)
            localExecutor
                .execute(
                    prompt = "hello",
                    userMessageId = MessageId("u1"),
                    assistantMessageId = MessageId("a1"),
                    chatId = ChatId("c1"),
                    userHasImage = false,
                    modelType = ModelType.DEFAULT,
                    backgroundInferenceEnabled = false,
                ).toList()

            assertEquals(EntitlementState.NotEntitled, entitlementPort.entitlementState.value)
        }

    @Test
    fun `unauthenticated inference failure reports unauthenticated denial even when locally signed in`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Entitled(), isAuthenticated = { true })
            val throwingFactory =
                FakeInferenceFactory().apply {
                    serviceMap[ModelType.DEFAULT] =
                        FakeLlmInferencePort().apply {
                            promptFlowOverride =
                                kotlinx.coroutines.flow.flow {
                                    throw ProvidedInferenceException.Unauthenticated()
                                }
                        }
                }
            val localExecutor = createExecutor(inferenceFactory = throwingFactory, entitlementPort = entitlementPort)
            localExecutor
                .execute(
                    prompt = "hello",
                    userMessageId = MessageId("u1"),
                    assistantMessageId = MessageId("a1"),
                    chatId = ChatId("c1"),
                    userHasImage = false,
                    modelType = ModelType.DEFAULT,
                    backgroundInferenceEnabled = false,
                ).toList()

            assertEquals(EntitlementState.SignedOut, entitlementPort.entitlementState.value)
        }

    private fun fastConfig(): ActiveModelConfiguration =
        ActiveModelConfiguration(
            modelId = "test-model",
            id = LocalModelConfigurationId("fast"),
            isLocal = true,
            name = "Fast",
            systemPrompt = "System",
            temperature = 0.7,
            topK = 40,
            topP = 0.9,
            maxTokens = 100,
            minP = 0.0,
            repetitionPenalty = 1.0,
            contextWindow = 4096,
            thinkingEnabled = false,
            isMultimodal = false,
        )
}
