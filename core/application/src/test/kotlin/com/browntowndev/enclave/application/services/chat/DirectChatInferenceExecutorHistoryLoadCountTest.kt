package com.browntowndev.enclave.application.services.chat

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.usecase.FakeInferenceFactory
import com.browntowndev.enclave.application.usecase.FakeInferenceService
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.application.usecase.chat.DummySearchIntentClassifier
import com.browntowndev.enclave.application.usecase.chat.DummyToolExecutor
import com.browntowndev.enclave.application.usecase.chat.TurnContextContributors
import com.browntowndev.enclave.application.usecase.chat.TurnContextDependencies
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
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
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.core.testing.FakeEntitlementPort

/**
 * ENC-641: an ordinary text turn must load the conversation history once
 * (turn-local snapshot shared by URL registration, image resolution, and
 * rehydration) instead of three times, and must not re-read the current
 * message by id.
 */
class DirectChatInferenceExecutorHistoryLoadCountTest {
    private class CountingMessagePort(
        private val delegate: FakeMessagePort,
    ) : MessagePort by delegate {
        var getMessagesForChatCalls = 0
        var getMessageByIdCalls = 0
        var resolveLatestImageCalls = 0

        override suspend fun getMessagesForChat(chatId: ChatId): List<Message> {
            getMessagesForChatCalls++
            return delegate.getMessagesForChat(chatId)
        }

        override suspend fun getMessageById(id: MessageId): Message? {
            getMessageByIdCalls++
            return delegate.getMessageById(id)
        }

        override suspend fun resolveLatestImageBearingUserMessage(
            chatId: ChatId,
            currentUserMessageId: MessageId,
        ): ResolvedImageTarget? {
            resolveLatestImageCalls++
            return delegate.resolveLatestImageBearingUserMessage(chatId, currentUserMessageId)
        }
    }

    @Test
    fun `ordinary text turn loads history once and never re-reads current message by id`() =
        runTest {
            val chatId = ChatId("c1")
            val priorUser =
                Message(
                    id = MessageId("u0"), chatId = chatId,
                    content = Content(text = "see https://example.com/a"), role = Role.USER, createdAt = 1L,
                )
            val priorAssistant =
                Message(
                    id = MessageId("a0"), chatId = chatId,
                    content = Content(text = "answer"), role = Role.ASSISTANT, createdAt = 2L,
                )
            val currentUser =
                Message(
                    id = MessageId("u1"), chatId = chatId,
                    content = Content(text = "follow up"), role = Role.USER, createdAt = 3L,
                )
            val counting =
                CountingMessagePort(
                    FakeMessagePort(initial = listOf(priorUser, priorAssistant, currentUser)),
                )
            val factory = FakeInferenceFactory()
            val service =
                FakeInferenceService(ModelType.DEFAULT).apply {
                    setEmittedEvents(listOf(InferenceEvent.Finished(ModelType.DEFAULT)))
                }
            factory.serviceMap[ModelType.DEFAULT] = service
            val capabilities = GetProviderCapabilitiesUseCase()
            val executor =
                DirectChatInferenceExecutor(
                    monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
                    inferenceFactory = factory,
                    activeModelProvider = FakeActiveModelProvider(configuration = null),
                    messageRepository = counting,
                    settingsRepository = FakeSettingsPort(),
                    entitlementPort = FakeEntitlementPort(),
                    memoriesRepository = FakeMemoriesPort(),
                    embeddingEnginePort = FakeEmbeddingEngine(),
                    promptComposer = FakePromptComposer().apply { resultOverride = "" },
                    defaultModelRepository = FakeDefaultModelPort(),
                    mediaProviderRepository = FakeMediaProviderPort(),
                    mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
                    getProviderCapabilitiesUseCase = capabilities,
                    searchIntentClassifier = FakeSearchIntentClassifier(),
                    toolExecutor = FakeToolExecutor(),
                    ioDispatcher = Dispatchers.Unconfined,
                    clock = SystemClock(),)

            executor
                .execute(
                    prompt = "follow up",
                    userMessageId = currentUser.id,
                    assistantMessageId = MessageId("a1"),
                    chatId = chatId,
                    userHasImage = false,
                    modelType = ModelType.DEFAULT,
                    backgroundInferenceEnabled = false,
                ).toList()

            assertEquals(1, counting.getMessagesForChatCalls, "history loads per turn")
            assertEquals(0, counting.getMessageByIdCalls, "current-message by-id reads per turn")
            assertEquals(0, counting.resolveLatestImageCalls, "repository image resolution calls per turn")
            // Rehydration still received the snapshot history.
            assertEquals(2, service.getHistory().size)
        }

    @Test
    fun `preparer resolves prior image from turn snapshot without repository reads`() =
        runTest {
            val chatId = ChatId("chat")
            val priorWithImage = Message(
                id = MessageId("prior"), chatId = chatId,
                content = Content(text = "look", imageUris = listOf("file:///prior.jpg")),
                role = Role.USER, createdAt = 1L,
            )
            val currentUser = Message(
                id = MessageId("user"), chatId = chatId,
                content = Content(text = "what is it?"), role = Role.USER, createdAt = 2L,
            )
            val repository = FakeMessagePort(initial = listOf(priorWithImage, currentUser)).apply {
                getMessagesForChatFailure = IllegalStateException("must not be called")
                getMessageByIdFailure = IllegalStateException("must not be called")
                resolvedImageTarget = null
            }
            val visionConfig = ActiveModelConfiguration(
                modelId = "vision-model",
                id = LocalModelConfigurationId("fast-vision"),
                isLocal = true,
                name = "Fast Vision",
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
                isMultimodal = true,
            )
            val capabilities = GetProviderCapabilitiesUseCase()
            val toolArgumentsCodecPort = FakeToolArgumentsCodecPort()
            val memoriesRepository = FakeMemoriesPort()
            val activeModelProvider = FakeActiveModelProvider(configuration = visionConfig)
            val defaultModelRepository = FakeDefaultModelPort()
            val turnContextDependencies =
                TurnContextDependencies(
                    memoriesRepository = memoriesRepository,
                    toolArgumentsCodecPort = toolArgumentsCodecPort,
                    toolExecutor = DummyToolExecutor,
                    searchIntentClassifier = DummySearchIntentClassifier,
                    activeModelProvider = activeModelProvider,
                    messageRepository = repository,
                    defaultModelRepository = defaultModelRepository,
                    mediaProviderRepository = FakeMediaProviderPort(),
                    mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
                    getProviderCapabilitiesUseCase = capabilities,
                )
            val preparer = ChatInferenceRequestPreparer(
                turnContextDependencies = turnContextDependencies,
                monotonicToolActivation = FakeMonotonicToolActivationPort(),
                settingsRepository = FakeSettingsPort(),
                entitlementPort = FakeEntitlementPort(),
                cacEffectiveEndpointPort = FakeCacEffectiveEndpointPort(),
                embeddingEnginePort = FakeEmbeddingEngine(),
                promptComposer = FakePromptComposer().apply { resultOverride = "" },
                turnContextContributors =
                    TurnContextContributors.defaults(dependencies = turnContextDependencies),
                clock = SystemClock(),)

            val request = preparer(
                prompt = "what is it?",
                chatId = chatId,
                userMessageId = currentUser.id,
                assistantMessageId = MessageId("assistant"),
                modelType = ModelType.DEFAULT,
                historyMessages = listOf(priorWithImage, currentUser),
            )

            assertEquals(listOf("file:///prior.jpg"), request.options.imageUris)
        }
}
