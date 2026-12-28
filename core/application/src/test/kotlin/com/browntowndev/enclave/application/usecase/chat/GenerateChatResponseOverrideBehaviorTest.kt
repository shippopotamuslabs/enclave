package com.browntowndev.enclave.application.usecase.chat

import kotlinx.coroutines.Dispatchers

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.application.usecase.FakeInferenceLockManager
import com.browntowndev.enclave.application.usecase.FakePipelineExecutor
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatInferenceExecutorPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.fakeActiveModelProvider
import com.browntowndev.enclave.core.testing.fakeMessageRepository
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/**
 * Behavioral MD01 tests: verifies that [ChatResponseMode.Other] resolves the
 * explicit override config and threads it to [ChatInferenceExecutorPort.executeWithOverride],
 * and that the FAST slot assignment is never consulted for resolution.
 */
class GenerateChatResponseOverrideBehaviorTest {
    private val noOpTracker =
        object : ExtractedUrlTrackerPort {
            override val urls: Set<String> get() = emptySet()

            override fun add(url: String) {}

            override fun clear() {}
        }

    @Nested
    @DisplayName("MD01 — API override resolves explicit config, never FAST slot")
    inner class ApiOverride {
        @Test
        @DisplayName("MD01 — Other(API override) threads 'Grok Beta' config to executeWithOverride")
        fun md01_apiOverrideThreadedToExecutor() =
            runTest {
                val fastSlotConfig = activeApiConfig(name = "Fast Slot Model", id = ApiModelConfigurationId("fast-slot"))
                val overrideConfig = activeApiConfig(name = "Grok Beta", id = ApiModelConfigurationId("api-grok-beta"))

                val activeModelProvider =
                    fakeActiveModelProvider(
                        fastConfig = fastSlotConfig,
                        visionConfig = null,
                        overrideConfig = overrideConfig,
                    )

                val executor = FakeChatInferenceExecutorPort()

                val chatRepository = FakeChatPort()
                val messageRepository =
                    fakeMessageRepository(
                        initialMessages =
                            listOf(
                                Message(
                                    id = MessageId("1"),
                                    chatId = ChatId("3"),
                                    content = Content(text = "Hello"),
                                ),
                            ),
                    )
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
                        chatInferenceExecutor = executor,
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

                val override =
                    ChatModelOverride.Api(
                        configId = ApiModelConfigurationId("api-grok-beta"),
                        displayName = "Grok Beta",
                    )

                useCase(
                    prompt = "Hello",
                    userMessageId = MessageId("1"),
                    assistantMessageId = MessageId("2"),
                    chatId = ChatId("3"),
                    responseMode = ChatResponseMode.Other(modelOverride = override),
                    backgroundInferenceEnabled = false,
                ).toList()

                // The executor must receive the resolved OVERRIDE config, not the FAST slot.
                val resolvedConfig = executor.executeWithOverrideConfigurations.single()
                assertEquals("Grok Beta", resolvedConfig.name)
                assertEquals(ApiModelConfigurationId("api-grok-beta"), resolvedConfig.id)

                // Resolution must go through the override seam, never the FAST slot.
                assertEquals(0, activeModelProvider.requestedModelTypes.count { it == ModelType.DEFAULT })
                assertTrue(activeModelProvider.requestedOverrides.contains(override))
            }
    }

    @Nested
    @DisplayName("MD01 — Local override resolves explicit config, never FAST slot")
    inner class LocalOverride {
        @Test
        @DisplayName("MD01 — Other(Local override) threads 'Qwen Override' config to executeWithOverride")
        fun md01_localOverrideThreadedToExecutor() =
            runTest {
                val fastSlotConfig = activeApiConfig(name = "Fast Slot Model", id = ApiModelConfigurationId("fast-slot"))
                val overrideConfig =
                    activeLocalConfig(
                        name = "Qwen Override",
                        id = LocalModelConfigurationId("local-qwen-preset"),
                    )

                val activeModelProvider =
                    fakeActiveModelProvider(
                        fastConfig = fastSlotConfig,
                        visionConfig = null,
                        overrideConfig = overrideConfig,
                    )

                val executor = FakeChatInferenceExecutorPort()

                val chatRepository = FakeChatPort()
                val messageRepository =
                    fakeMessageRepository(
                        initialMessages =
                            listOf(
                                Message(
                                    id = MessageId("1"),
                                    chatId = ChatId("3"),
                                    content = Content(text = "Hello"),
                                ),
                            ),
                    )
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
                        chatInferenceExecutor = executor,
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

                val override =
                    ChatModelOverride.Local(
                        configId = LocalModelConfigurationId("local-qwen-preset"),
                        displayName = "Qwen Override",
                    )

                useCase(
                    prompt = "Hello",
                    userMessageId = MessageId("1"),
                    assistantMessageId = MessageId("2"),
                    chatId = ChatId("3"),
                    responseMode = ChatResponseMode.Other(modelOverride = override),
                    backgroundInferenceEnabled = false,
                ).toList()

                // The executor must receive the resolved OVERRIDE config, not the FAST slot.
                val resolvedConfig = executor.executeWithOverrideConfigurations.single()
                assertEquals("Qwen Override", resolvedConfig.name)
                assertEquals(LocalModelConfigurationId("local-qwen-preset"), resolvedConfig.id)
                assertTrue(resolvedConfig.isLocal)

                // Resolution must go through the override seam, never the FAST slot.
                assertEquals(0, activeModelProvider.requestedModelTypes.count { it == ModelType.DEFAULT })
                assertTrue(activeModelProvider.requestedOverrides.contains(override))
            }
    }

    private fun activeApiConfig(
        name: String,
        id: ApiModelConfigurationId,
    ): ActiveModelConfiguration =
        ActiveModelConfiguration(
            modelId = name.lowercase().replace(" ", "-"),
            id = id,
            isLocal = false,
            name = name,
            systemPrompt = null,
            reasoningEffort = null,
            temperature = 0.7,
            topK = 40,
            topP = 0.95,
            maxTokens = 512,
            minP = 0.0,
            repetitionPenalty = 1.1,
            contextWindow = 4096,
            thinkingEnabled = false,
        )

    private fun activeLocalConfig(
        name: String,
        id: LocalModelConfigurationId,
    ): ActiveModelConfiguration =
        ActiveModelConfiguration(
            modelId = name.lowercase().replace(" ", "-"),
            id = id,
            isLocal = true,
            name = name,
            systemPrompt = null,
            reasoningEffort = null,
            temperature = 0.7,
            topK = 40,
            topP = 0.95,
            maxTokens = 512,
            minP = 0.0,
            repetitionPenalty = 1.1,
            contextWindow = 4096,
            thinkingEnabled = false,
        )
}
