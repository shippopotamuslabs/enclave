package com.browntowndev.enclave.application.usecase.chat

import kotlinx.coroutines.Dispatchers

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.port.repository.MessagePort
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
import com.browntowndev.enclave.core.testing.FatalTestError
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
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageVisionAnalysis
import com.browntowndev.enclave.domain.model.chat.ResolvedImageTarget
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import com.browntowndev.enclave.core.testing.FakeEntitlementPort

class GenerateChatResponseUseCaseImageToolTest {
    @Test
    fun `DEFAULT multimodal models send imageUris directly without pre-analysis`() =
        runTest {
            val inferenceFactory = FakeInferenceFactory()
            val fastService =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(listOf(InferenceEvent.Finished(ModelType.DEFAULT)))
                }
            val visionService = FakeInferenceService(ModelType.VISION)
            inferenceFactory.serviceMap[ModelType.DEFAULT] = fastService
            inferenceFactory.serviceMap[ModelType.VISION] = visionService

            val messageRepository =
                fakeMessageRepository(
                    initialMessages =
                        listOf(
                            Message(
                                id = MessageId("1"),
                                chatId = ChatId("chat"),
                                content = Content(text = "What should I fix?", imageUris = listOf("file:///tmp/image.jpg")),
                                role = Role.USER,
                            ),
                        ),
                    resolvedImageTarget =
                        ResolvedImageTarget(
                            userMessageId = MessageId("1"),
                            imageUris = listOf("file:///tmp/image.jpg"),
                        ),
                )

            val useCase =
                createUseCase(
                    inferenceFactory = inferenceFactory,
                    messageRepository = messageRepository,
                    activeModelProvider =
                        fakeActiveModelProvider(
                            fastConfig = fastVisionConfig(),
                            visionConfig = null,
                        ),
                    settingsRepository = fakeSettingsRepository(),
                )

            useCase(
                prompt = "What should I fix?",
                userMessageId = MessageId("1"),
                assistantMessageId = MessageId("2"),
                chatId = ChatId("chat"),
                responseMode = ChatResponseMode.Default,
                backgroundInferenceEnabled = false,
            ).toList()

            assertEquals(listOf(ModelType.DEFAULT), inferenceFactory.resolvedTypes)
            assertEquals(listOf("file:///tmp/image.jpg"), fastService.getSentOptions().single().imageUris)
            assertTrue(fastService.getSentPrompts().single().contains("The user attached one or more images."))
            assertFalse(fastService.getSentPrompts().single().contains("attached_image_inspect"))
            assertFalse(fastService.getSentPrompts().single().contains("Attached image description:"))
        }

    @Test
    fun `DEFAULT multimodal models persist image context on follow-up turns`() =
        runTest {
            val inferenceFactory = FakeInferenceFactory()
            val fastService =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(listOf(InferenceEvent.Finished(ModelType.DEFAULT)))
                }
            inferenceFactory.serviceMap[ModelType.DEFAULT] = fastService

            val currentMessage =
                Message(
                    id = MessageId("2"),
                    chatId = ChatId("chat"),
                    content = Content(text = "What was the brand?"), // No image attached to THIS message
                    role = Role.USER,
                )

            val messageRepository =
                fakeMessageRepository(
                    resolvedImageTarget =
                        ResolvedImageTarget(
                            userMessageId = MessageId("1"), // Resolved from PREVIOUS message
                            imageUris = listOf("file:///tmp/image.jpg"),
                        ),
                    // The previous image-bearing message is part of chat history;
                    // the turn snapshot (ENC-641) resolves from it directly.
                    initialMessages =
                        listOf(
                            Message(
                                id = MessageId("1"),
                                chatId = ChatId("chat"),
                                content = Content(text = "brand?", imageUris = listOf("file:///tmp/image.jpg")),
                                role = Role.USER,
                                createdAt = 1L,
                            ),
                            currentMessage,
                        ),
                )

            val useCase =
                createUseCase(
                    inferenceFactory = inferenceFactory,
                    messageRepository = messageRepository,
                    activeModelProvider =
                        fakeActiveModelProvider(
                            fastConfig = fastVisionConfig(),
                            visionConfig = null,
                        ),
                    settingsRepository = fakeSettingsRepository(),
                )

            useCase(
                prompt = "What was the brand?",
                userMessageId = MessageId("2"),
                assistantMessageId = MessageId("3"),
                chatId = ChatId("chat"),
                responseMode = ChatResponseMode.Default,
                backgroundInferenceEnabled = false,
            ).toList()

            assertEquals(listOf("file:///tmp/image.jpg"), fastService.getSentOptions().single().imageUris)
            assertTrue(fastService.getSentPrompts().single().contains("The user attached one or more images."))
        }

    @Test
    fun `COUNCIL image attachments enable attached image inspect contract when API vision is configured`() =
        runTest {
            val inferenceFactory = FakeInferenceFactory()
            val pipelineExecutor = FakePipelineExecutor()

            val messageRepository =
                fakeMessageRepository(
                    initialMessages =
                        listOf(
                            Message(
                                id = MessageId("1"),
                                chatId = ChatId("chat"),
                                content = Content(text = "Inspect this", imageUris = listOf("file:///photo.jpg")),
                                role = Role.USER,
                            ),
                        ),
                    resolvedImageTarget =
                        ResolvedImageTarget(
                            userMessageId = MessageId("1"),
                            imageUris = listOf("file:///photo.jpg"),
                        ),
                )

            val useCase =
                createUseCase(
                    inferenceFactory = inferenceFactory,
                    messageRepository = messageRepository,
                    activeModelProvider =
                        fakeActiveModelProvider(
                            fastConfig = fastTextConfig(),
                            visionConfig = apiVisionConfig(),
                        ),
                    settingsRepository = fakeSettingsRepository(),
                    pipelineExecutor = pipelineExecutor,
                )

            useCase(
                prompt = "Inspect this",
                userMessageId = MessageId("1"),
                assistantMessageId = MessageId("2"),
                chatId = ChatId("chat"),
                responseMode = ChatResponseMode.Council(),
                backgroundInferenceEnabled = false,
            ).toList()

            val capturedPrompt = pipelineExecutor.lastUserMessage.orEmpty()
            assertTrue(capturedPrompt.contains("attached_image_inspect"))
            assertTrue(capturedPrompt.contains("Inspect this"))
        }

    @Test
    fun `COUNCIL generic Exception from pipeline emits Failed snapshot`() =
        runTest {
            val pipelineExecutor = FakePipelineExecutor().apply { shouldThrow = RuntimeException("pipeline boom") }
            val messageRepository =
                fakeMessageRepository(
                    initialMessages =
                        listOf(
                            Message(
                                id = MessageId("1"),
                                chatId = ChatId("chat"),
                                content = Content(text = "Inspect this"),
                                role = Role.USER,
                            ),
                        ),
                )
            val useCase =
                createUseCase(
                    inferenceFactory = FakeInferenceFactory(),
                    messageRepository = messageRepository,
                    activeModelProvider = fakeActiveModelProvider(fastConfig = fastTextConfig(), visionConfig = null),
                    settingsRepository = fakeSettingsRepository(),
                    pipelineExecutor = pipelineExecutor,
                )

            val emissions =
                useCase(
                    prompt = "Inspect this",
                    userMessageId = MessageId("1"),
                    assistantMessageId = MessageId("2"),
                    chatId = ChatId("chat"),
                    responseMode = ChatResponseMode.Council(),
                    backgroundInferenceEnabled = false,
                ).toList()

            val snapshot = emissions.last().messages.values.single()
            assertTrue(snapshot.failureErrorCategory != null)
            assertFalse(snapshot.completedButNotSaved)
        }

    @Test
    fun `COUNCIL Error from pipeline propagates unchanged without emitting Failed`() =
        runTest {
            val error = FatalTestError(4)
            val pipelineExecutor = FakePipelineExecutor().apply { shouldThrow = error }
            val messageRepository =
                fakeMessageRepository(
                    initialMessages =
                        listOf(
                            Message(
                                id = MessageId("1"),
                                chatId = ChatId("chat"),
                                content = Content(text = "Inspect this"),
                                role = Role.USER,
                            ),
                        ),
                )
            val useCase =
                createUseCase(
                    inferenceFactory = FakeInferenceFactory(),
                    messageRepository = messageRepository,
                    activeModelProvider = fakeActiveModelProvider(fastConfig = fastTextConfig(), visionConfig = null),
                    settingsRepository = fakeSettingsRepository(),
                    pipelineExecutor = pipelineExecutor,
                )

            val thrown =
                assertThrows<FatalTestError> {
                    useCase(
                        prompt = "Inspect this",
                        userMessageId = MessageId("1"),
                        assistantMessageId = MessageId("2"),
                        chatId = ChatId("chat"),
                        responseMode = ChatResponseMode.Council(),
                        backgroundInferenceEnabled = false,
                    ).toList()
                }
            assertSame(error, thrown)
        }

    @Test
    fun `DEFAULT non vision models expose attached image inspect when API vision is configured`() =
        runTest {
            val inferenceFactory = FakeInferenceFactory()
            val fastService =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(listOf(InferenceEvent.Finished(ModelType.DEFAULT)))
                }
            inferenceFactory.serviceMap[ModelType.DEFAULT] = fastService

            val messageRepository =
                fakeMessageRepository(
                    initialMessages =
                        listOf(
                            Message(
                                id = MessageId("1"),
                                chatId = ChatId("chat"),
                                content = Content(text = "What color is the bicycle?", imageUris = listOf("file:///photo.jpg")),
                                role = Role.USER,
                            ),
                        ),
                    resolvedImageTarget =
                        ResolvedImageTarget(
                            userMessageId = MessageId("1"),
                            imageUris = listOf("file:///photo.jpg"),
                        ),
                )

            val useCase =
                createUseCase(
                    inferenceFactory = inferenceFactory,
                    messageRepository = messageRepository,
                    activeModelProvider =
                        fakeActiveModelProvider(
                            fastConfig = fastTextConfig(),
                            visionConfig = apiVisionConfig(),
                        ),
                    settingsRepository = fakeSettingsRepository(),
                )

            useCase(
                prompt = "What color is the bicycle?",
                userMessageId = MessageId("1"),
                assistantMessageId = MessageId("2"),
                chatId = ChatId("chat"),
                responseMode = ChatResponseMode.Default,
                backgroundInferenceEnabled = false,
            ).toList()

            val options = fastService.getSentOptions().single()
            assertTrue(options.toolingEnabled)
            assertTrue(options.activeTools.contains(ToolDefinition.ATTACHED_IMAGE_INSPECT))
            assertTrue(fastService.getSentPrompts().single().contains("use attached_image_inspect"))
            assertEquals(listOf(ModelType.DEFAULT), inferenceFactory.resolvedTypes)
        }

    @Test
    fun `mined image tool call persists as segment with no tool markup in text`() =
        runTest {
            val inferenceFactory = FakeInferenceFactory()
            val inferenceService =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(
                        listOf(
                            InferenceEvent.ToolCallsStarted(
                                calls =
                                    listOf(
                                        com.browntowndev.enclave.domain.model.inference.AgentToolCall(
                                            callId = "c1",
                                            name = "attached_image_inspect",
                                            argumentsJson = """{"question":"What color is the bicycle?"}""",
                                        ),
                                    ),
                                modelType = ModelType.DEFAULT,
                            ),
                            InferenceEvent.ToolCallFinished(
                                callId = "c1",
                                toolName = "attached_image_inspect",
                                resultJson = """{"analysis":"It is red."}""",
                                softFailure = false,
                                truncated = false,
                                modelType = ModelType.DEFAULT,
                            ),
                            InferenceEvent.PartialResponse(
                                chunk = "Based on the image, the bicycle is red.",
                                modelType = ModelType.DEFAULT,
                            ),
                            InferenceEvent.Finished(ModelType.DEFAULT),
                        ),
                    )
                }
            inferenceFactory.serviceMap[ModelType.DEFAULT] = inferenceService
            val chatRepository = FakeChatPort()

            val messageRepository =
                fakeMessageRepository(
                    initialMessages =
                        listOf(
                            Message(
                                id = MessageId("1"),
                                chatId = ChatId("chat"),
                                content = Content(text = "What color is the bicycle?", imageUris = listOf("file:///photo.jpg")),
                                role = Role.USER,
                            ),
                        ),
                    resolvedImageTarget =
                        ResolvedImageTarget(
                            userMessageId = MessageId("1"),
                            imageUris = listOf("file:///photo.jpg"),
                        ),
                )

            val useCase =
                createUseCase(
                    inferenceFactory = inferenceFactory,
                    messageRepository = messageRepository,
                    chatRepository = chatRepository,
                    activeModelProvider =
                        fakeActiveModelProvider(
                            fastConfig = fastTextConfig(),
                            visionConfig = apiVisionConfig(),
                        ),
                    settingsRepository = fakeSettingsRepository(),
                )

            useCase(
                prompt = "What color is the bicycle?",
                userMessageId = MessageId("1"),
                assistantMessageId = MessageId("2"),
                chatId = ChatId("chat"),
                responseMode = ChatResponseMode.Default,
                backgroundInferenceEnabled = false,
            ).toList()

            val persisted =
                chatRepository.messages().single { it.id == MessageId("2") }.content.text
            assertFalse(persisted.contains("attached_image_inspect"))
            assertFalse(persisted.contains("<tool_result>"))
            assertTrue(persisted.contains("Based on the image, the bicycle is red."))
            val segments =
                chatRepository.messages().single { it.id == MessageId("2") }.transcriptSegments
            assertTrue(
                segments.any { segment ->
                    segment is com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment.ToolCalls &&
                        segment.calls.any { it.toolName == "attached_image_inspect" }
                },
            )
        }

    @Test
    fun `historical image messages rehydrate with persisted analysis`() =
        runTest {
            val inferenceFactory = FakeInferenceFactory()
            val fastService =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(listOf(InferenceEvent.Finished(ModelType.DEFAULT)))
                }
            inferenceFactory.serviceMap[ModelType.DEFAULT] = fastService

            val priorUser =
                Message(
                    id = MessageId("prior-user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "", imageUris = listOf("file:///prior.jpg")),
                    role = Role.USER,
                    messageState = MessageState.COMPLETE,
                )
            val currentUser =
                Message(
                    id = MessageId("1"),
                    chatId = ChatId("chat"),
                    content = Content(text = "What changed?"),
                    role = Role.USER,
                )
            val analysis =
                MessageVisionAnalysis(
                    id = "analysis-1",
                    userMessageId = MessageId("prior-user"),
                    imageUri = "file:///prior.jpg",
                    promptText = "",
                    analysisText = "A cracked pipe joint under the sink.",
                    modelType = ModelType.VISION,
                    createdAt = 1L,
                    updatedAt = 1L,
                )

            val messageRepository =
                fakeMessageRepository(
                    initialMessages = listOf(priorUser, currentUser),
                    visionAnalyses = listOf(analysis),
                )

            val useCase =
                createUseCase(
                    inferenceFactory = inferenceFactory,
                    messageRepository = messageRepository,
                    activeModelProvider =
                        fakeActiveModelProvider(
                            fastConfig = fastTextConfig(),
                            visionConfig = apiVisionConfig(),
                        ),
                    settingsRepository = fakeSettingsRepository(),
                )

            useCase(
                prompt = "What changed?",
                userMessageId = MessageId("1"),
                assistantMessageId = MessageId("2"),
                chatId = ChatId("chat"),
                responseMode = ChatResponseMode.Default,
                backgroundInferenceEnabled = false,
            ).toList()

            assertTrue(
                fastService
                    .getHistory()
                    .single()
                    .content
                    .contains("A cracked pipe joint under the sink."),
            )
            assertFalse(
                fastService
                    .getHistory()
                    .single()
                    .content
                    .contains("[User attached one or more images]"),
            )
        }

    private fun createUseCase(
        inferenceFactory: FakeInferenceFactory,
        messageRepository: MessagePort,
        activeModelProvider: ActiveModelProviderPort,
        settingsRepository: SettingsPort,
        pipelineExecutor: FakePipelineExecutor = FakePipelineExecutor(),
        chatRepository: ChatPort = FakeChatPort(),
    ): GenerateChatResponseUseCase {
        val directExecutor =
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
        val extractedUrlTracker =
            object : ExtractedUrlTrackerPort {
                override val urls: Set<String> get() = emptySet()

                override fun add(url: String) {}

                override fun clear() {}
            }
        val embeddingEngine = FakeEmbeddingEngine()
        val clock = SystemClock()
        val snapshotPort = FakeActiveChatTurnSnapshotPort()
        return GenerateChatResponseUseCase(
            pipelineExecutor = pipelineExecutor,
            chatRepository = chatRepository,
            messageRepository = messageRepository,
            activeModelProvider = activeModelProvider,
            extractedUrlTracker = extractedUrlTracker,
            chatInferenceExecutor = directExecutor,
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
                    extractedUrlTracker = extractedUrlTracker,
                ),
            turnSessionRegistry = TurnSessionRegistry(),)
    }

    private fun fastTextConfig(): ActiveModelConfiguration =
        ActiveModelConfiguration(
            modelId = "test-model",
            id = LocalModelConfigurationId("fast-text"),
            isLocal = true,
            name = "Fast",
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
            isMultimodal = false,
        )

    private fun fastVisionConfig(): ActiveModelConfiguration =
        fastTextConfig().copy(
            id = LocalModelConfigurationId("fast-vision"),
            name = "Fast Vision",
            isMultimodal = true,
        )

    private fun apiVisionConfig(): ActiveModelConfiguration =
        ActiveModelConfiguration(
            modelId = "test-model",
            id = ApiModelConfigurationId("vision-api"),
            isLocal = false,
            name = "Vision API",
            systemPrompt = "Inspect the image carefully.",
            reasoningEffort = null,
            temperature = 0.2,
            topK = 40,
            topP = 0.95,
            maxTokens = 1024,
            minP = 0.0,
            repetitionPenalty = 1.0,
            contextWindow = 8192,
            thinkingEnabled = false,
            isMultimodal = true,
        )
}
