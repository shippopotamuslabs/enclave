// MockK is used only for LiteRT-LM SDK types (com.google.ai.edge.litertlm.*), a third-party SDK boundary.
@file:Suppress("ForbiddenMockKInTests")

package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import app.cash.turbine.test
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.Engine
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TeardownLoggingTest {
    private val localModelRepository = FakeLocalModelPort()
    private val activeModelProvider = FakeActiveModelProvider()
    private val toolExecutor = FakeToolExecutor()

    private lateinit var manager: ConversationManagerImpl
    private val mockEngine = mockk<Engine>(relaxed = true)
    private val mockConversation = mockk<Conversation>(relaxed = true)

    @BeforeEach
    fun setUp() {
        manager =
            ConversationManagerImpl(
                monotonicToolActivation = InMemoryMonotonicToolActivationStore(),
                toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
                externalFilesDirectory = ExternalFilesDirectoryPort { null },
                imageToPngBytes = { error("No image expected") },
                localModelRepository = localModelRepository,
                activeModelProvider = activeModelProvider,
                toolExecutor = toolExecutor,
                embeddingEnginePort = FakeEmbeddingEngine(),
                toolSearchResolverPort = FakeToolSearchResolverPort(),
                modelIntegrityVerifier = com.browntowndev.enclave.core.testing.FakeModelFileIntegrityVerifier(),
            )

        manager.engineCreatorHolder.override = { _, _, _, _, _ -> mockEngine }

        every { mockEngine.createConversation(any()) } returns mockConversation
        every { mockConversation.isAlive } returns true

        // Configure a valid model setup
        val configId = LocalModelConfigurationId("config-1")
        activeModelProvider.configuration =
            ActiveModelConfiguration(
                id = configId,
                isLocal = true,
                name = "Test Model",
                modelId = configId.value,
                systemPrompt = "System",
                temperature = null,
                topK = null,
                topP = null,
                maxTokens = 512,
                minP = 0.0,
                repetitionPenalty = 1.1,
                contextWindow = 4096,
                thinkingEnabled = false,
            )
        registerAsset(configId, "model.bin")
    }

    @Test
    fun `engine initialization failure teardown is logged`() =
        runTest {
            withRecordingDebugLog { logging ->
                // Given: engine initialization throws
                val initError = RuntimeException("Init failed")
                every { mockEngine.initialize() } throws initError

                // And: teardown throws
                val teardownError = RuntimeException("Teardown failed")
                every { mockEngine.close() } throws teardownError

                // When: getConversation is called
                assertThrows(RuntimeException::class.java) {
                    runBlocking {
                        manager.getConversation(ModelType.DEFAULT, null, onLoadingStarted = {})
                    }
                }

                // Then: A warning records the teardown failure. DebugLog
                // sanitizes throwables, so assert on the scrubbed message
                // instead of instance identity.
                assertTrue(
                    logging.warningWithThrowableCalls.any {
                        it.tag == "ConversationManagerPort" &&
                            it.message == "Failed to close engine during error cleanup" &&
                            it.throwable.message?.contains(teardownError.message.orEmpty()) == true
                    },
                )
            }
        }

    @Test
    fun `engine initialization failure teardown logged and original error propagated`() =
        runTest {
            withRecordingDebugLog { logging ->
                // Given: engine initialization throws
                val initError = RuntimeException("ORIGINAL_INIT_ERROR")
                every { mockEngine.initialize() } throws initError

                // And: teardown throws
                val teardownError = RuntimeException("Teardown failed")
                every { mockEngine.close() } throws teardownError

                // When: getConversation is called
                val exception =
                    assertThrows(RuntimeException::class.java) {
                        runBlocking {
                            manager.getConversation(ModelType.DEFAULT, null, onLoadingStarted = {})
                        }
                    }

                // Then: The original error is propagated (wrapped in IllegalStateException)
                var rootCause: Throwable? = exception
                while (rootCause?.cause != null && rootCause.cause != rootCause) {
                    rootCause = rootCause.cause
                }
                assertTrue(rootCause?.message == "ORIGINAL_INIT_ERROR")

                // And: Teardown failure was logged. DebugLog sanitizes
                // throwables, so assert on the scrubbed message instead
                // of instance identity.
                assertTrue(
                    logging.warningWithThrowableCalls.any {
                        it.tag == "ConversationManagerPort" &&
                            it.message.contains("cleanup") &&
                            it.throwable.message?.contains(teardownError.message.orEmpty()) == true
                    },
                )
            }
        }

    @Test
    fun `inference reset teardown failure is logged`() =
        runTest {
            withRecordingDebugLog { logging ->
                // Given: Inference service with fake manager
                val fakeManager = FakeConversationManager()
                val service =
                    LiteRtInferenceServiceImpl(
                        conversationManager = fakeManager,
                        nativeToolTurnsProvider = fakeManager,
                        processThinkingTokens = ProcessThinkingTokensUseCase(),
                        toolExecutionEventPort = FakeToolExecutionEventPort(),
                        modelType = ModelType.DEFAULT,
                    )

                // And: Inference fails, requiring reset
                fakeManager.getConversationFailure = RuntimeException("Inference failed")

                // And: reset teardown fails
                val teardownError = RuntimeException("Reset teardown failed")
                fakeManager.closeEngineFailure = teardownError

                // When: inference is attempted
                service
                    .sendPrompt(
                        prompt = "test",
                        options = GenerationOptions(reasoningBudget = 0, modelType = ModelType.DEFAULT),
                        closeConversation = false,
                    ).test {
                        // Flow will eventually emit an error event and then finish
                        // Note: Loading might not be emitted if getConversation throws before it calls the callback
                        val event = awaitItem()
                        assertTrue(event is InferenceEvent.Error)
                        awaitComplete()
                    }

                // Then: A warning records the reset teardown failure. DebugLog
                // sanitizes throwables, so assert on the scrubbed message
                // instead of instance identity.
                assertTrue(
                    logging.warningWithThrowableCalls.any {
                        it.tag == "LiteRtInferenceService" &&
                            it.message == "Failed to close engine during inference reset" &&
                            it.throwable.message?.contains(teardownError.message.orEmpty()) == true
                    },
                )
            }
        }

    private fun registerAsset(
        configId: LocalModelConfigurationId,
        localFileName: String,
    ) {
        val assetId = LocalModelId("asset-${configId.value}")
        kotlinx.coroutines.runBlocking {
            localModelRepository.upsertLocalAsset(
                LocalModelAsset(
                    metadata =
                        LocalModelMetadata(
                            id = assetId,
                            huggingFaceModelName = "test/model",
                            remoteFileName = localFileName,
                            localFileName = localFileName,
                            sha256 = "abc123",
                            sizeInBytes = 1024L,
                            modelFileFormat = ModelFileFormat.GGUF,
                        ),
                    configurations = emptyList(),
                ),
            )
            localModelRepository.upsertLocalConfiguration(
                LocalModelConfiguration(
                    id = configId,
                    localModelId = assetId,
                    displayName = "Test",
                    maxTokens = 512,
                    contextWindow = 4096,
                    temperature = 0.7,
                    topP = 0.9,
                    topK = 40,
                    repetitionPenalty = 1.1,
                    systemPrompt = "System",
                ),
            )
        }
    }
}
