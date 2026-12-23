@file:Suppress("ForbiddenMockKInTests") // OpenAIClient/AnthropicClient/genai Client are third-party SDK types; MockK is used only for them.

package com.browntowndev.enclave.core.infrastructure.inference

import com.anthropic.client.AnthropicClient
import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.NoopToolSearchEmbeddingCachePort
import com.browntowndev.enclave.core.infrastructure.inference.InMemoryMonotonicToolActivationStore
import com.browntowndev.enclave.application.usecase.inference.InferenceType
import com.browntowndev.enclave.application.util.FakeToolEnvelopeParserPort
import com.browntowndev.enclave.application.util.FakeToolStreamGatePort
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.google.genai.Client
import com.openai.client.OpenAIClient
import io.mockk.mockk
import javax.inject.Provider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

class InferenceFactoryImplTest {
    private val defaultModelRepository = FakeFailingDefaultModelRepository()
    private val localModelRepository = FakeLocalModelPort()
    private val activeModelProvider = FakeActiveModelProvider()
    private val apiModelRepository = FakeApiModelPort()
    private val apiKeyProvider = FakeApiKeyProvider()
    private val processThinkingTokens = FakeProcessThinkingTokensUseCase()
    private val llamaEngine = FakeLlamaEnginePort()
    private val llamaSessionManager = LlamaChatSessionManager(llamaEngine)
    private val conversationProvider: Provider<ConversationManagerPort> = providerOf(FakeConversationManager())
    private val openAiClientProvider = FakeOpenAiClientProviderPort()
    private val anthropicClientProvider = FakeAnthropicClientProviderPort()
    private val googleGenAiClientProvider = FakeGoogleGenAiClientProviderPort()
    private val loggingPort = FakeLoggingPort()
    private val inferenceLockManager = FakeInferenceLockManager()
    private val agentLoopPort = FakeAgentLoopPort()
    private val toolExecutor = FakeToolExecutor()
    private val openAiClient = mockk<OpenAIClient>(relaxed = true)
    private val anthropicClient = mockk<AnthropicClient>(relaxed = true)
    private val googleClient = mockk<Client>(relaxed = true)
    private val embeddingEnginePort: EmbeddingEnginePort = FakeEmbeddingEngine()
    private val telemetryEventPort = FakeTelemetryEventPort()

    private lateinit var factory: InferenceFactoryImpl

    @BeforeEach
    fun setUp() {
        openAiClientProvider.client = openAiClient
        anthropicClientProvider.client = anthropicClient
        googleGenAiClientProvider.client = googleClient

        factory =
            InferenceFactoryImpl(
                modelIntegrityVerifier = com.browntowndev.enclave.core.testing.FakeModelFileIntegrityVerifier(),
                openRouterAppInfo = OpenRouterAppInfo(packageName = "com.browntowndev.enclave", label = "Enclave"),
                llamaInferenceFiles = FakeLlamaInferenceFiles(),
                defaultModelRepository = defaultModelRepository,
                localModelRepository = localModelRepository,
                activeModelProvider = activeModelProvider,
                apiModelRepository = apiModelRepository,
                apiKeyProvider = apiKeyProvider,
                processThinkingTokens = processThinkingTokens,
                llamaChatSessionManagerProvider = providerOf(llamaSessionManager),
                conversationManagerProvider = conversationProvider,
                openAiClientProvider = openAiClientProvider,
                anthropicClientProvider = anthropicClientProvider,
                googleGenAiClientProvider = googleGenAiClientProvider,
                loggingPort = loggingPort,
                inferenceLockManager = inferenceLockManager,
                toolExecutionEventPort = FakeToolExecutionEventPort(),
                agentLoopPort = agentLoopPort,
                toolExecutorPort = toolExecutor,
                toolEnvelopeParserPort = FakeToolEnvelopeParserPort(),
                toolStreamGatePort = FakeToolStreamGatePort(),
                telemetrySupport = testInferenceTelemetrySupport(),
                telemetryEventPort = telemetryEventPort,
                embeddingEnginePort = embeddingEnginePort,
                toolSearchResolverPort = FakeToolSearchResolverPort(),
                monotonicToolActivation = InMemoryMonotonicToolActivationStore(),
                toolSearchEmbeddingCache = NoopToolSearchEmbeddingCachePort,
                compactionSummarizer = CompactionSummarizerPort.Dummy,
                deviceMemoryProbe = DeviceMemoryProbePort.Permissive,
                providedTokenPort = FakeProvidedInferenceTokenPort(),
                providedEndpointPort = FakeProvidedEndpointsPort(),
                providedHttpClient = okhttp3.OkHttpClient(),
            )
    }

    @Test
    fun `withInferenceService reuses local service when same SHA-256 model requested by different ModelType`() =
        runTest {
            val assignmentFast =
                DefaultModelAssignment(modelType = ModelType.FAST, localConfigId = LocalModelConfigurationId("config-fast"))
            val assignmentThinking =
                DefaultModelAssignment(modelType = ModelType.THINKING, localConfigId = LocalModelConfigurationId("config-thinking"))

            // Same model binary (same SHA-256 and extension) but different configs — should still share the engine
            val assetFast =
                com.browntowndev.enclave.domain.model.config.LocalModelAsset(
                    metadata =
                        com.browntowndev.enclave.domain.model.config.LocalModelMetadata(
                            id = LocalModelId("1"),
                            huggingFaceModelName = "test/model",
                            remoteFileName = "model.gguf",
                            localFileName = "model.gguf",
                            sha256 = "12345",
                            sizeInBytes = 1000L,
                            modelFileFormat = com.browntowndev.enclave.domain.model.inference.ModelFileFormat.GGUF,
                        ),
                    configurations = emptyList(),
                )

            val assetThinking =
                com.browntowndev.enclave.domain.model.config.LocalModelAsset(
                    metadata =
                        com.browntowndev.enclave.domain.model.config.LocalModelMetadata(
                            id = LocalModelId("1"),
                            huggingFaceModelName = "test/model",
                            remoteFileName = "model.gguf",
                            localFileName = "model.gguf",
                            sha256 = "12345",
                            sizeInBytes = 1000L,
                            modelFileFormat = com.browntowndev.enclave.domain.model.inference.ModelFileFormat.GGUF,
                        ),
                    configurations = emptyList(),
                )

            defaultModelRepository.seed(assignmentFast)
            defaultModelRepository.seed(assignmentThinking)
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("config-fast"), assetFast)
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("config-thinking"), assetThinking)

            val first = factory.withInferenceService(ModelType.FAST) { it }
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertEquals(first, second)
        }

    @Test
    fun `withInferenceService unloads previous local engine when different local model requested`() =
        runTest {
            val assignmentFast = DefaultModelAssignment(modelType = ModelType.FAST, localConfigId = LocalModelConfigurationId("config-1"))
            val assignmentThinking =
                DefaultModelAssignment(modelType = ModelType.THINKING, localConfigId = LocalModelConfigurationId("config-2"))

            val asset1 =
                com.browntowndev.enclave.domain.model.config.LocalModelAsset(
                    metadata =
                        com.browntowndev.enclave.domain.model.config.LocalModelMetadata(
                            id = LocalModelId("1"),
                            huggingFaceModelName = "test/model1",
                            remoteFileName = "model1.gguf",
                            localFileName = "model1.gguf",
                            sha256 = "11111",
                            sizeInBytes = 1000L,
                            modelFileFormat = com.browntowndev.enclave.domain.model.inference.ModelFileFormat.GGUF,
                        ),
                    configurations = emptyList(),
                )

            val asset2 =
                com.browntowndev.enclave.domain.model.config.LocalModelAsset(
                    metadata =
                        com.browntowndev.enclave.domain.model.config.LocalModelMetadata(
                            id = LocalModelId("2"),
                            huggingFaceModelName = "test/model2",
                            remoteFileName = "model2.gguf",
                            localFileName = "model2.gguf",
                            sha256 = "22222",
                            sizeInBytes = 1000L,
                            modelFileFormat = com.browntowndev.enclave.domain.model.inference.ModelFileFormat.GGUF,
                        ),
                    configurations = emptyList(),
                )

            defaultModelRepository.seed(assignmentFast)
            defaultModelRepository.seed(assignmentThinking)
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("config-1"), asset1)
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("config-2"), asset2)

            val first = factory.withInferenceService(ModelType.FAST) { it }
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(first, second)
        }

    @Test
    fun `withInferenceService recreates API service when preset model changes under same config`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("7"))
            var config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("7"),
                    modelId = "gpt-4o",
                    displayName = "Thinking preset",
                )
            val credentials = apiCredentials()

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val first = factory.withInferenceService(ModelType.THINKING) { it }

            config = config.copy(modelId = "gpt-5")
            apiModelRepository.seedConfigurations(listOf(config))
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(first, second)
        }

    @Test
    fun `withInferenceService recreates API service when api key changes under same config and alias`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("7"))
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("7"),
                    modelId = "gpt-4o",
                    displayName = "Thinking preset",
                )
            val credentials = apiCredentials()
            var apiKey = "secret-a"

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", apiKey)

            val first = factory.withInferenceService(ModelType.THINKING) { it }

            apiKey = "secret-b"
            apiKeyProvider.saveApiKey("alias", apiKey)
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(first, second)
        }

    @Test
    fun `withInferenceService recreates OpenRouter service when preferred provider changes`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("9"))
            var config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("9"),
                    modelId = "openai/gpt-5.2:nitro",
                    displayName = "Router preset",
                    openRouterRouting = OpenRouterRoutingConfiguration(preferredProvider = "together"),
                )
            val credentials = apiCredentials(provider = ApiProvider.OPENROUTER)

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val first = factory.withInferenceService(ModelType.THINKING) { it }

            config =
                config.copy(
                    openRouterRouting = OpenRouterRoutingConfiguration(preferredProvider = "deepinfra"),
                )
            apiModelRepository.seedConfigurations(listOf(config))
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(first, second)
        }

    @Test
    fun `withInferenceService unloads local engine when switching to API model if no other role uses it`() =
        runTest {
            val localAssignment = DefaultModelAssignment(modelType = ModelType.FAST, localConfigId = LocalModelConfigurationId("config-1"))
            val apiAssignment = DefaultModelAssignment(modelType = ModelType.FAST, apiConfigId = ApiModelConfigurationId("7"))

            val asset =
                com.browntowndev.enclave.domain.model.config.LocalModelAsset(
                    metadata =
                        com.browntowndev.enclave.domain.model.config.LocalModelMetadata(
                            id = LocalModelId("1"),
                            huggingFaceModelName = "test/model",
                            remoteFileName = "model.gguf",
                            localFileName = "model.gguf",
                            sha256 = "12345",
                            sizeInBytes = 1000L,
                            modelFileFormat = com.browntowndev.enclave.domain.model.inference.ModelFileFormat.GGUF,
                        ),
                    configurations = emptyList(),
                )

            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("7"),
                    modelId = "gpt-4o",
                    displayName = "API preset",
                )
            val credentials = apiCredentials()

            // First load local model
            defaultModelRepository.seed(localAssignment)
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("config-1"), asset)

            val localService = factory.withInferenceService(ModelType.FAST) { it }

            // Then switch FAST to API model
            defaultModelRepository.seed(apiAssignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val apiService = factory.withInferenceService(ModelType.FAST) { it }

            assertNotSame(localService, apiService)
        }

    @Test
    fun `withInferenceService keeps local engine when switching one role to API model if another role still uses it`() =
        runTest {
            val localAssignmentFast =
                DefaultModelAssignment(modelType = ModelType.FAST, localConfigId = LocalModelConfigurationId("config-fast"))
            val localAssignmentThinking =
                DefaultModelAssignment(modelType = ModelType.THINKING, localConfigId = LocalModelConfigurationId("config-thinking"))
            val apiAssignmentThinking = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("7"))

            // Same SHA-256 but different configs — should share the engine
            val assetFast =
                com.browntowndev.enclave.domain.model.config.LocalModelAsset(
                    metadata =
                        com.browntowndev.enclave.domain.model.config.LocalModelMetadata(
                            id = LocalModelId("1"),
                            huggingFaceModelName = "test/model",
                            remoteFileName = "model.gguf",
                            localFileName = "model.gguf",
                            sha256 = "12345",
                            sizeInBytes = 1000L,
                            modelFileFormat = com.browntowndev.enclave.domain.model.inference.ModelFileFormat.GGUF,
                        ),
                    configurations = emptyList(),
                )

            val assetThinking =
                com.browntowndev.enclave.domain.model.config.LocalModelAsset(
                    metadata =
                        com.browntowndev.enclave.domain.model.config.LocalModelMetadata(
                            id = LocalModelId("1"),
                            huggingFaceModelName = "test/model",
                            remoteFileName = "model.gguf",
                            localFileName = "model.gguf",
                            sha256 = "12345",
                            sizeInBytes = 1000L,
                            modelFileFormat = com.browntowndev.enclave.domain.model.inference.ModelFileFormat.GGUF,
                        ),
                    configurations = emptyList(),
                )

            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("7"),
                    modelId = "gpt-4o",
                    displayName = "API preset",
                )
            val credentials = apiCredentials()

            // Load local model for both FAST and THINKING
            defaultModelRepository.seed(localAssignmentFast)
            defaultModelRepository.seed(localAssignmentThinking)
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("config-fast"), assetFast)
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("config-thinking"), assetThinking)

            val localServiceFast = factory.withInferenceService(ModelType.FAST) { it }
            val localServiceThinking = factory.withInferenceService(ModelType.THINKING) { it }

            assertEquals(localServiceFast, localServiceThinking) // They share the same instance

            // Switch THINKING to API model
            defaultModelRepository.seed(apiAssignmentThinking)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val apiServiceThinking = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(localServiceFast, apiServiceThinking)

            // FAST should still return the same local instance
            val localServiceFastAfterSwitch = factory.withInferenceService(ModelType.FAST) { it }
            assertEquals(localServiceFast, localServiceFastAfterSwitch)
        }

    @Test
    fun `withInferenceService keeps separate API service instances per model type`() =
        runTest {
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("7"),
                    modelId = "gpt-5",
                    displayName = "Shared preset",
                )
            val credentials = apiCredentials()

            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.FAST,
                    apiConfigId = ApiModelConfigurationId("7"),
                ))
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.THINKING,
                    apiConfigId = ApiModelConfigurationId("7"),
                ))
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val fastService = factory.withInferenceService(ModelType.FAST) { it }
            val thinkingService = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(fastService, thinkingService)
        }

    @Test
    fun `withInferenceService injects EmbeddingEnginePort into RustLoop search coordinator`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("9"))
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("9"),
                    modelId = "openai/gpt-5.2:nitro",
                    displayName = "Router preset",
                )
            val credentials = apiCredentials(provider = ApiProvider.OPENROUTER)

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val service = factory.withInferenceService(ModelType.THINKING) { it }

            assertTrue(service is RustLoopInferenceService)
            val coordinatorField =
                RustLoopInferenceService::class.java.getDeclaredField("searchToolsHostCoordinator")
            coordinatorField.isAccessible = true
            val coordinator = coordinatorField.get(service)
            val engineField = coordinator.javaClass.getDeclaredField("embeddingEngine")
            engineField.isAccessible = true
            assertSame(embeddingEnginePort, engineField.get(coordinator))
        }

    @Test
    fun `withInferenceService routes openrouter credentials to dedicated service`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("9"))
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("9"),
                    modelId = "openai/gpt-5.2:nitro",
                    displayName = "Router preset",
                )
            val credentials = apiCredentials(provider = ApiProvider.OPENROUTER)

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val service = factory.withInferenceService(ModelType.THINKING) { it }

            assertTrue(service is RustLoopInferenceService)
            val request = openAiClientProvider.getClientRequests.last()
            assertEquals("secret", request.apiKey)
            assertEquals(ApiProvider.OPENROUTER.defaultBaseUrl(), request.baseUrl)
        }

    @Test
    fun `withInferenceService routes anthropic credentials to dedicated service`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("10"))
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("10"),
                    apiCredentialsId = ApiCredentialsId("12"),
                    modelId = "claude-sonnet-4-20250514",
                    displayName = "Anthropic preset",
                )
            val credentials =
                apiCredentials(
                    provider = ApiProvider.ANTHROPIC,
                    baseUrl = null,
                    id = ApiCredentialsId("12"),
                )

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val service = factory.withInferenceService(ModelType.THINKING) { it }

            assertTrue(service is RustLoopInferenceService)
            val request = anthropicClientProvider.getClientRequests.last()
            assertEquals("secret", request.apiKey)
            assertEquals(null, request.baseUrl)
            assertEquals(emptyMap<String, String>(), request.headers)
        }

    @Test
    fun `withInferenceService routes google credentials to dedicated service`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("13"))
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("13"),
                    apiCredentialsId = ApiCredentialsId("12"),
                    modelId = "gemini-2.5-flash",
                    displayName = "Google preset",
                )
            val credentials =
                apiCredentials(
                    provider = ApiProvider.GOOGLE,
                    baseUrl = null,
                    id = ApiCredentialsId("12"),
                )

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val service = factory.withInferenceService(ModelType.THINKING) { it }

            assertTrue(service is RustLoopInferenceService)
            val request = googleGenAiClientProvider.getClientRequests.last()
            assertEquals("secret", request.apiKey)
            assertEquals(ApiProvider.GOOGLE.defaultBaseUrl(), request.baseUrl)
            assertEquals(emptyMap<String, String>(), request.headers)
        }

    @Test
    fun `withInferenceService rejects fal credentials for chat inference`() =
        runTest {
            val thrown =
                runCatching {
                    resolveApiService(
                        provider = ApiProvider.FAL,
                        modelType = ModelType.THINKING,
                        apiConfigId = ApiModelConfigurationId("fal-config"),
                        apiCredentialsId = ApiCredentialsId("fal-creds"),
                        modelId = "fal-ai/flux-pro/kontext",
                    )
                }.exceptionOrNull()

            assertTrue(thrown is IllegalStateException)
            assertEquals("fal.ai is media-only and cannot be used for chat inference.", thrown?.message)
        }

    @Test
    fun `withRawApiServiceForConfig rejects fal credentials for chat inference`() =
        runTest {
            val configId = ApiModelConfigurationId("fal-raw-config")
            val credsId = ApiCredentialsId("fal-raw-creds")
            apiModelRepository.seedConfigurations(listOf(
                apiModelConfiguration(
                    id = configId,
                    apiCredentialsId = credsId,
                    modelId = "fal-ai/flux-pro/kontext",
                    displayName = "FAL preset",
                )))
            apiModelRepository.seedCredentials(listOf(apiCredentials(id = credsId, provider = ApiProvider.FAL)))
            apiKeyProvider.saveApiKey("alias", "secret")

            val thrown =
                runCatching {
                    factory.withRawApiServiceForConfig(configId) { it }
                }.exceptionOrNull()

            assertTrue(thrown is IllegalStateException)
            assertEquals("fal.ai is media-only and cannot be used for chat inference.", thrown?.message)
        }

    @Test
    fun `vault rotation on the same credentials row yields a new proxy service carrying the new vault id`() =
        runTest {
            val configId = ApiModelConfigurationId("vault-config")
            val credsId = ApiCredentialsId("vault-creds")
            defaultModelRepository.seed(
                DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = configId),
            )
            apiModelRepository.seedConfigurations(listOf(
                apiModelConfiguration(
                    id = configId,
                    apiCredentialsId = credsId,
                    modelId = "gpt-5",
                    displayName = "Vault preset",
                )))
            fun vaultedCreds(vaultId: String) =
                apiCredentials(id = credsId, provider = ApiProvider.OPENAI).copy(
                    credentialAlias = com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker.aliasFor(vaultId),
                    encryptedApiKey = null,
                )
            apiModelRepository.seedCredentials(listOf(vaultedCreds("cred-1")))

            val first = factory.withInferenceService(ModelType.THINKING) { it }
            assertEquals("cred-1", vaultCredentialIdOf(first))

            apiModelRepository.seedCredentials(listOf(vaultedCreds("cred-2")))
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(first, second)
            assertEquals("cred-2", vaultCredentialIdOf(second))

            val third = factory.withInferenceService(ModelType.THINKING) { it }
            assertSame(second, third)
        }

    @Test
    fun `withRawApiServiceForConfig builds the BYOK proxy service for a vaulted credential`() =
        runTest {
            val configId = ApiModelConfigurationId("vault-raw-config")
            val credsId = ApiCredentialsId("vault-raw-creds")
            apiModelRepository.seedConfigurations(listOf(
                apiModelConfiguration(
                    id = configId,
                    apiCredentialsId = credsId,
                    modelId = "gpt-5",
                    displayName = "Vault preset",
                )))
            apiModelRepository.seedCredentials(listOf(
                apiCredentials(id = credsId, provider = ApiProvider.OPENAI).copy(
                    credentialAlias = com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker.aliasFor("cred-9"),
                    encryptedApiKey = null,
                )))

            val service = factory.withRawApiServiceForConfig(configId) { it }

            assertTrue(service is ByokProxyInferenceServiceImpl, "$service")
            assertEquals("cred-9", vaultCredentialIdOf(service))
        }

    @Test
    fun `withRawApiServiceForConfig rejects a vaulted Anthropic credential with the dedicated mismatch`() =
        runTest {
            val configId = ApiModelConfigurationId("vault-raw-anthropic-config")
            val credsId = ApiCredentialsId("vault-raw-anthropic-creds")
            apiModelRepository.seedConfigurations(listOf(
                apiModelConfiguration(
                    id = configId,
                    apiCredentialsId = credsId,
                    modelId = "claude-sonnet-4-5",
                    displayName = "Vault Anthropic preset",
                )))
            apiModelRepository.seedCredentials(listOf(
                apiCredentials(id = credsId, provider = ApiProvider.ANTHROPIC).copy(
                    credentialAlias = com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker.aliasFor("cred-7"),
                    encryptedApiKey = null,
                )))

            val thrown =
                runCatching {
                    factory.withRawApiServiceForConfig(configId) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "$thrown")
            assertTrue(
                thrown?.message.orEmpty().contains("cannot be used for chat yet"),
                thrown?.message,
            )
            assertFalse(thrown?.message.orEmpty().contains("No API key for alias"), thrown?.message)
        }

    private fun vaultCredentialIdOf(service: com.browntowndev.enclave.application.port.inference.LlmInferencePort): String {
        val raw: Any =
            if (service is RustLoopInferenceService) {
                val innerField = RustLoopInferenceService::class.java.getDeclaredField("inner")
                innerField.isAccessible = true
                innerField.get(service)
            } else {
                service
            }
        assertTrue(raw is ByokProxyInferenceServiceImpl, "$raw")
        val idField = ByokProxyInferenceServiceImpl::class.java.getDeclaredField("vaultCredentialId")
        idField.isAccessible = true
        return idField.get(raw) as String
    }

    @Test
    fun `withInferenceService resolves default baseUrl for openrouter when configured baseUrl is null`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("9"))
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("9"),
                    modelId = "openai/gpt-5.2:nitro",
                    displayName = "Router preset",
                )
            val credentials = apiCredentials(provider = ApiProvider.OPENROUTER, baseUrl = null)

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val service = factory.withInferenceService(ModelType.THINKING) { it }

            assertTrue(service is RustLoopInferenceService)
            // Verify the client provider was called with the resolved base URL
            val request = openAiClientProvider.getClientRequests.last()
            assertEquals("secret", request.apiKey)
            assertEquals("https://openrouter.ai/api/v1", request.baseUrl)
        }

    @Test
    fun `SCN-FACTORY-001 factory builds DeepSeekInferenceServiceImpl for DEEPSEEK credentials`() =
        runTest {
            val configId = ApiModelConfigurationId("deepseek-config")
            val credsId = ApiCredentialsId("deepseek-creds")
            apiModelRepository.seedConfigurations(listOf(
                apiModelConfiguration(
                    id = configId,
                    apiCredentialsId = credsId,
                    modelId = "deepseek-chat",
                    displayName = "DeepSeek preset",
                )))
            apiModelRepository.seedCredentials(listOf(
                apiCredentials(
                    id = credsId,
                    provider = ApiProvider.DEEPSEEK,
                    baseUrl = null,
                )))
            apiKeyProvider.saveApiKey("alias", "ds-secret")

            val service = factory.withRawApiServiceForConfig(configId) { it }

            assertTrue(service.javaClass.name.contains("DeepSeekInferenceServiceImpl"))
        }

    @Test
    fun `SCN-FACTORY-002 blank base URL resolves to official DeepSeek endpoint`() =
        runTest {
            val configId = ApiModelConfigurationId("deepseek-config-2")
            val credsId = ApiCredentialsId("deepseek-creds-2")
            apiModelRepository.seedConfigurations(listOf(
                apiModelConfiguration(
                    id = configId,
                    apiCredentialsId = credsId,
                    modelId = "deepseek-chat",
                    displayName = "DeepSeek preset",
                )))
            apiModelRepository.seedCredentials(listOf(
                apiCredentials(
                    id = credsId,
                    provider = ApiProvider.DEEPSEEK,
                    baseUrl = "   ",
                )))
            apiKeyProvider.saveApiKey("alias", "ds-secret")

            factory.withRawApiServiceForConfig(configId) { it }

            val request = openAiClientProvider.getClientRequests.last()
            assertEquals("ds-secret", request.apiKey)
            assertEquals("https://api.deepseek.com", request.baseUrl)
        }

    @Test
    fun `withInferenceService routes zai credentials to openai client with default base url`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("zai-config"))
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("zai-config"),
                    modelId = "glm-4.6",
                    displayName = "Z.ai preset",
                )
            val credentials = apiCredentials(provider = ApiProvider.ZAI, baseUrl = null)

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val service = factory.withInferenceService(ModelType.THINKING) { it }

            assertTrue(service is RustLoopInferenceService)
            val request = openAiClientProvider.getClientRequests.last()
            assertEquals("secret", request.apiKey)
            assertEquals("https://api.z.ai/api/paas/v4", request.baseUrl)
        }

    @Test
    fun `withInferenceService resolves default baseUrl for xAI when configured baseUrl is blank`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("9"))
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("9"),
                    modelId = "grok-2",
                    displayName = "xAI preset",
                )
            val credentials = apiCredentials(provider = ApiProvider.XAI, baseUrl = "   ")

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val service = factory.withInferenceService(ModelType.THINKING) { it }

            assertTrue(service is RustLoopInferenceService)
            // Verify the client provider was called with the resolved base URL
            val request = openAiClientProvider.getClientRequests.last()
            assertEquals("secret", request.apiKey)
            assertEquals("https://api.x.ai/v1", request.baseUrl)
        }

    @Test
    fun `withInferenceService uses configured baseUrl when valid`() =
        runTest {
            val customUrl = "https://custom.endpoint.com/v1"
            val assignment = DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("9"))
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("9"),
                    modelId = "openai/gpt-5.2:nitro",
                    displayName = "Router preset",
                )
            val credentials = apiCredentials(provider = ApiProvider.OPENROUTER, baseUrl = customUrl)

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))
            apiKeyProvider.saveApiKey("alias", "secret")

            val service = factory.withInferenceService(ModelType.THINKING) { it }

            assertTrue(service is RustLoopInferenceService)
            // Verify the client provider was called with the custom base URL
            val request = openAiClientProvider.getClientRequests.last()
            assertEquals("secret", request.apiKey)
            assertEquals(customUrl, request.baseUrl)
        }

    @Test
    fun `withInferenceService routes vision slot through API services only`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.VISION, apiConfigId = ApiModelConfigurationId("vision-config"))
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("vision-config"),
                    apiCredentialsId = ApiCredentialsId("vision-creds"),
                    modelId = "gpt-4o",
                    displayName = "Vision preset",
                )

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(
                listOf(
                    apiCredentials(
                        provider = ApiProvider.OPENAI,
                        id = ApiCredentialsId("vision-creds"),
                    ),
                ),
            )
            apiKeyProvider.saveApiKey("alias", "secret")

            val service = factory.withInferenceService(ModelType.VISION) { it }

            assertTrue(service is RustLoopInferenceService)
            assertTrue(inferenceLockManager.acquiredTypes.contains(InferenceType.BYOK))
            assertFalse(inferenceLockManager.acquiredTypes.contains(InferenceType.ON_DEVICE))
        }

    @Test
    fun `withInferenceService maps IOException from default model lookup to InferenceIOException`() =
        runTest {
            defaultModelRepository.getDefaultFailure = java.io.IOException("io fail")

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.FAST) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceIOException)
            assertEquals("io fail", thrown?.message)
            assertTrue((thrown as InferenceIOException).cause is java.io.IOException)
        }


    @Test
    fun `withInferenceService fails explicitly when no default assignment exists`() =
        runTest {
            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.FAST) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertEquals("No default assignment for FAST", thrown?.message)
        }

    @Test
    fun `withInferenceService fails explicitly when assignment has no local or API config`() =
        runTest {
            defaultModelRepository.seed(
                DefaultModelAssignment(modelType = ModelType.FAST),
            )

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.FAST) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertEquals("No local or API config assigned for FAST", thrown?.message)
        }

    @Test
    fun `withInferenceService fails loudly with auth telemetry instead of misleading no-config error when API key is missing`() =
        runTest {
            val credentials = apiCredentials(provider = ApiProvider.OPENROUTER, id = ApiCredentialsId("cred-fast"))
            val apiConfig =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("cfg-fast"),
                    apiCredentialsId = credentials.id,
                    modelId = "muse-ember-1.1",
                    displayName = "Muse Ember 1.1",
                )
            apiModelRepository.seedCredentials(listOf(credentials))
            apiModelRepository.seedConfigurations(listOf(apiConfig))
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.FAST,
                    apiConfigId = apiConfig.id,
                ),
            )

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.FAST) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertTrue(
                thrown?.message?.contains("API key is missing for FAST") == true,
                "Expected explicit missing-API-key message, got: ${thrown?.message}",
            )
            assertTrue(
                loggingPort.errorCalls.any { it.message.contains("Assignment mismatch: API key missing") },
            )
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("inference.assignment_resolve", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
        }

    @Test
    fun `withInferenceService fails loudly with resource-not-found telemetry when API config is missing`() =
        runTest {
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.FAST,
                    apiConfigId = ApiModelConfigurationId("missing-api-config"),
                ),
            )

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.FAST) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertEquals("Assigned API model configuration for FAST could not be found.", thrown?.message)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("inference.assignment_resolve", outcome.operationName)
            assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, outcome.errorType)
        }

    @Test
    fun `withInferenceService logs warning without terminal failure telemetry when falling back to local config`() =
        runTest {
            val credentials = apiCredentials(provider = ApiProvider.OPENROUTER, id = ApiCredentialsId("cred-both"))
            val apiConfig =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("cfg-both"),
                    apiCredentialsId = credentials.id,
                    modelId = "muse-ember-1.1",
                )
            apiModelRepository.seedCredentials(listOf(credentials))
            apiModelRepository.seedConfigurations(listOf(apiConfig))
            val localConfigId = LocalModelConfigurationId("local-fallback")
            localModelRepository.seedAssetForConfig(
                localConfigId,
                com.browntowndev.enclave.domain.model.config.LocalModelAsset(
                    metadata =
                        com.browntowndev.enclave.domain.model.config.LocalModelMetadata(
                            id = LocalModelId("1"),
                            huggingFaceModelName = "test/model",
                            remoteFileName = "model.gguf",
                            localFileName = "model.gguf",
                            sha256 = "12345",
                            sizeInBytes = 1000L,
                            modelFileFormat = com.browntowndev.enclave.domain.model.inference.ModelFileFormat.GGUF,
                        ),
                    configurations = emptyList(),
                ),
            )
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.FAST,
                    localConfigId = localConfigId,
                    apiConfigId = apiConfig.id,
                ),
            )

            val service = factory.withInferenceService(ModelType.FAST) { it }

            assertTrue(service is RustLoopInferenceService)
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
            assertTrue(
                loggingPort.warningCalls.any { (_, message) ->
                    message.contains("Assignment mismatch: API key missing") &&
                        message.contains("falling back to assigned local configuration")
                },
            )
        }

    @Test
    fun `withInferenceService fails loudly with specific mismatch telemetry when VISION API key is missing`() =
        runTest {
            val credentials = apiCredentials(provider = ApiProvider.OPENROUTER, id = ApiCredentialsId("cred-vision"))
            val apiConfig =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("cfg-vision"),
                    apiCredentialsId = credentials.id,
                    modelId = "vision-model",
                    displayName = "Vision API",
                )
            apiModelRepository.seedCredentials(listOf(credentials))
            apiModelRepository.seedConfigurations(listOf(apiConfig))
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.VISION,
                    apiConfigId = apiConfig.id,
                ),
            )

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.VISION) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertTrue(
                thrown?.message?.contains("API key is missing for VISION") == true,
                "Expected explicit missing-API-key message for VISION, got: ${thrown?.message}",
            )
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("inference.assignment_resolve", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
        }

    @Test
    fun `withInferenceService fails explicitly when local asset is missing for assignment`() =
        runTest {
            val localConfigId = LocalModelConfigurationId("missing-asset-config")
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.FAST,
                    localConfigId = localConfigId,
                ),
            )

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.FAST) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertEquals("No asset found for config $localConfigId (FAST)", thrown?.message)
        }

    @Test
    fun `withInferenceServiceForLocalConfig fails explicitly when override asset is missing`() =
        runTest {
            val configId = LocalModelConfigurationId("missing-override-config")

            val thrown =
                runCatching {
                    factory.withInferenceServiceForLocalConfig(configId) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertEquals("No override asset found for config $configId", thrown?.message)
        }

    private fun localAsset(
        sha256: String,
        fileName: String = "model.gguf",
        id: String = "1",
    ): com.browntowndev.enclave.domain.model.config.LocalModelAsset =
        com.browntowndev.enclave.domain.model.config.LocalModelAsset(
            metadata =
                com.browntowndev.enclave.domain.model.config.LocalModelMetadata(
                    id = LocalModelId(id),
                    huggingFaceModelName = "test/model",
                    remoteFileName = fileName,
                    localFileName = fileName,
                    sha256 = sha256,
                    sizeInBytes = 1000L,
                    modelFileFormat = com.browntowndev.enclave.domain.model.inference.ModelFileFormat.GGUF,
                ),
            configurations = emptyList(),
        )

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService reuses API service on equal config`() =
        runTest {
            seedApiAssignment()

            val first = factory.withInferenceService(ModelType.THINKING) { it }
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertSame(first, second)
            assertEquals(1, openAiClientProvider.getClientCalls)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService reuses API service when only display name changes`() =
        runTest {
            var config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("7"),
                    modelId = "gpt-4o",
                    displayName = "Thinking preset",
                )

            seedApiAssignment(config = config)

            val first = factory.withInferenceService(ModelType.THINKING) { it }

            config = config.copy(displayName = "Renamed preset")
            apiModelRepository.seedConfigurations(listOf(config))
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertSame(first, second)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService recreates API service when custom headers change`() =
        runTest {
            var config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("7"),
                    modelId = "gpt-4o",
                    displayName = "Thinking preset",
                )

            seedApiAssignment(config = config)

            val first = factory.withInferenceService(ModelType.THINKING) { it }

            config = config.copy(customHeaders = mapOf("X-Test" to "one"))
            apiModelRepository.seedConfigurations(listOf(config))
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(first, second)
            assertEquals("one", openAiClientProvider.getClientRequests.last().headers["X-Test"])
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService recreates API service when base URL changes`() =
        runTest {
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("7"),
                    modelId = "gpt-4o",
                    displayName = "Thinking preset",
                )
            var credentials = apiCredentials()

            seedApiAssignment(credentials = credentials)

            val first = factory.withInferenceService(ModelType.THINKING) { it }

            credentials = credentials.copy(baseUrl = "https://custom.endpoint.com/v1")
            apiModelRepository.seedCredentials(listOf(credentials))
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(first, second)
            assertEquals("https://custom.endpoint.com/v1", openAiClientProvider.getClientRequests.last().baseUrl)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService recreates API service when reasoning effort changes`() =
        runTest {
            var config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("7"),
                    modelId = "gpt-4o",
                    displayName = "Thinking preset",
                )

            seedApiAssignment(config = config)

            val first = factory.withInferenceService(ModelType.THINKING) { it }

            config = config.copy(reasoningEffort = ApiReasoningEffort.HIGH)
            apiModelRepository.seedConfigurations(listOf(config))
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(first, second)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService recreates API service when config id changes`() =
        runTest {
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("7"),
                    modelId = "gpt-4o",
                    displayName = "Thinking preset",
                )

            seedApiAssignment(config = config)

            val first = factory.withInferenceService(ModelType.THINKING) { it }

            val renamedConfig = config.copy(id = ApiModelConfigurationId("8"))
            defaultModelRepository.seed(
                DefaultModelAssignment(modelType = ModelType.THINKING, apiConfigId = ApiModelConfigurationId("8")),
            )
            apiModelRepository.seedConfigurations(listOf(renamedConfig))
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(first, second)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService closes previous local engine when slot model changes`() =
        runTest {
            val configId1 = LocalModelConfigurationId("config-1")
            val configId2 = LocalModelConfigurationId("config-2")

            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.FAST, localConfigId = configId1))
            localModelRepository.seedAssetForConfig(configId1, localAsset(sha256 = "11111"))

            val first = factory.withInferenceService(ModelType.FAST) { it }
            val unloadsAfterFirst = llamaEngine.unloadCount

            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.FAST, localConfigId = configId2))
            localModelRepository.seedAssetForConfig(configId2, localAsset(sha256 = "22222", fileName = "model2.gguf", id = "2"))
            val second = factory.withInferenceService(ModelType.FAST) { it }

            assertNotSame(first, second)
            assertEquals(unloadsAfterFirst + 1, llamaEngine.unloadCount)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService does not close shared local engine still used by another slot`() =
        runTest {
            val configFast = LocalModelConfigurationId("config-fast")
            val configThinking = LocalModelConfigurationId("config-thinking")

            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.FAST, localConfigId = configFast))
            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.THINKING, localConfigId = configThinking))
            localModelRepository.seedAssetForConfig(configFast, localAsset(sha256 = "12345"))
            localModelRepository.seedAssetForConfig(configThinking, localAsset(sha256 = "12345"))

            val fast = factory.withInferenceService(ModelType.FAST) { it }
            val thinking = factory.withInferenceService(ModelType.THINKING) { it }
            assertSame(fast, thinking)
            val unloadsBeforeSwitch = llamaEngine.unloadCount

            seedApiAssignment(
                config =
                    apiModelConfiguration(
                        id = ApiModelConfigurationId("7"),
                        modelId = "gpt-4o",
                        displayName = "API preset",
                    ),
            )

            val apiService = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(fast, apiService)
            assertEquals(unloadsBeforeSwitch, llamaEngine.unloadCount)
            assertSame(fast, factory.withInferenceService(ModelType.FAST) { it })
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService releases lock when service resolution fails`() =
        runTest {
            val localConfigId = LocalModelConfigurationId("missing-asset-config")
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.FAST,
                    localConfigId = localConfigId,
                ),
            )

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.FAST) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertEquals(listOf(InferenceType.ON_DEVICE), inferenceLockManager.acquiredTypes)
            assertEquals(listOf(InferenceType.ON_DEVICE), inferenceLockManager.releasedTypes)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService throws busy without running block when lock unavailable`() =
        runTest {
            inferenceLockManager.acquireResult = false
            var blockRan = false

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.FAST) {
                        blockRan = true
                    }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceBusyException, "expected InferenceBusyException but was $thrown")
            assertFalse(blockRan)
            assertTrue(inferenceLockManager.releasedTypes.isEmpty())
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService reuses then replaces Provided service on catalog model change`() =
        runTest {
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.MAIN,
                    source = com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED,
                    providedModelId = "openai/gpt-5",
                ),
            )

            val first = factory.withInferenceService(ModelType.MAIN) { it }
            val second = factory.withInferenceService(ModelType.MAIN) { it }
            assertSame(first, second)

            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.MAIN,
                    source = com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED,
                    providedModelId = "anthropic/claude-sonnet-4",
                ),
            )
            val third = factory.withInferenceService(ModelType.MAIN) { it }

            assertNotSame(first, third)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService reuses Anthropic service on equal config`() =
        runTest {
            seedApiAssignment(
                config =
                    apiModelConfiguration(
                        id = ApiModelConfigurationId("anthropic-config"),
                        apiCredentialsId = ApiCredentialsId("anthropic-creds"),
                        modelId = "claude-sonnet-4-20250514",
                        displayName = "Anthropic preset",
                    ),
                credentials =
                    apiCredentials(
                        provider = ApiProvider.ANTHROPIC,
                        baseUrl = null,
                        id = ApiCredentialsId("anthropic-creds"),
                    ),
            )

            val first = factory.withInferenceService(ModelType.THINKING) { it }
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertSame(first, second)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService recreates Anthropic service when api key changes`() =
        runTest {
            seedApiAssignment(
                config =
                    apiModelConfiguration(
                        id = ApiModelConfigurationId("anthropic-config"),
                        apiCredentialsId = ApiCredentialsId("anthropic-creds"),
                        modelId = "claude-sonnet-4-20250514",
                        displayName = "Anthropic preset",
                    ),
                credentials =
                    apiCredentials(
                        provider = ApiProvider.ANTHROPIC,
                        baseUrl = null,
                        id = ApiCredentialsId("anthropic-creds"),
                    ),
            )

            val first = factory.withInferenceService(ModelType.THINKING) { it }

            apiKeyProvider.saveApiKey("alias", "secret-b")
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(first, second)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService reuses Google service on equal config`() =
        runTest {
            seedApiAssignment(
                config =
                    apiModelConfiguration(
                        id = ApiModelConfigurationId("google-config"),
                        apiCredentialsId = ApiCredentialsId("google-creds"),
                        modelId = "gemini-2.5-flash",
                        displayName = "Google preset",
                    ),
                credentials =
                    apiCredentials(
                        provider = ApiProvider.GOOGLE,
                        baseUrl = null,
                        id = ApiCredentialsId("google-creds"),
                    ),
            )

            val first = factory.withInferenceService(ModelType.THINKING) { it }
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertSame(first, second)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService recreates Google service when model changes`() =
        runTest {
            var config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("google-config"),
                    apiCredentialsId = ApiCredentialsId("google-creds"),
                    modelId = "gemini-2.5-flash",
                    displayName = "Google preset",
                )

            seedApiAssignment(
                config = config,
                credentials =
                    apiCredentials(
                        provider = ApiProvider.GOOGLE,
                        baseUrl = null,
                        id = ApiCredentialsId("google-creds"),
                    ),
            )

            val first = factory.withInferenceService(ModelType.THINKING) { it }

            config = config.copy(modelId = "gemini-2.5-pro")
            apiModelRepository.seedConfigurations(listOf(config))
            val second = factory.withInferenceService(ModelType.THINKING) { it }

            assertNotSame(first, second)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService reuses local llama service on equal config`() =
        runTest {
            val configId = LocalModelConfigurationId("config-llama-reuse")

            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.FAST, localConfigId = configId))
            localModelRepository.seedAssetForConfig(configId, localAsset(sha256 = "aaaaa"))

            val first = factory.withInferenceService(ModelType.FAST) { it }
            val second = factory.withInferenceService(ModelType.FAST) { it }

            assertSame(first, second)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService builds unwrapped LiteRt service for non-gguf local model`() =
        runTest {
            val configId = LocalModelConfigurationId("config-litert")

            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.FAST, localConfigId = configId))
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(sha256 = "bbbbb", fileName = "model.tflite", id = "3"),
            )

            val service = factory.withInferenceService(ModelType.FAST) { it }

            assertTrue(service is LiteRtInferenceServiceImpl)
            assertFalse(service is RustLoopInferenceService)
        }

    private suspend fun seedApiAssignment(
        modelType: ModelType = ModelType.THINKING,
        config: ApiModelConfiguration =
            apiModelConfiguration(
                id = ApiModelConfigurationId("7"),
                modelId = "gpt-4o",
                displayName = "Thinking preset",
            ),
        credentials: ApiCredentials = apiCredentials(),
    ) {
        defaultModelRepository.seed(
            DefaultModelAssignment(modelType = modelType, apiConfigId = config.id),
        )
        apiModelRepository.seedConfigurations(listOf(config))
        apiModelRepository.seedCredentials(listOf(credentials))
        apiKeyProvider.saveApiKey("alias", "secret")
    }

    private fun apiCredentials(
        provider: ApiProvider = ApiProvider.OPENAI,
        baseUrl: String? = provider.defaultBaseUrl() ?: "https://api.openai.com/v1",
        id: ApiCredentialsId = ApiCredentialsId("11"),
    ): ApiCredentials =
        ApiCredentials(
            id = id,
            displayName = "OpenAI",
            provider = provider,
            baseUrl = baseUrl,
            credentialAlias = "alias",
        )

    private fun apiModelConfiguration(
        id: ApiModelConfigurationId,
        modelId: String,
        apiCredentialsId: ApiCredentialsId = ApiCredentialsId("11"),
        displayName: String = "Preset",
        openRouterRouting: OpenRouterRoutingConfiguration = OpenRouterRoutingConfiguration(),
    ): ApiModelConfiguration =
        ApiModelConfiguration(
            id = id,
            apiCredentialsId = apiCredentialsId,
            modelId = modelId,
            displayName = displayName,
            openRouterRouting = openRouterRouting,
        )

    private suspend fun resolveApiService(
        provider: ApiProvider,
        modelType: ModelType,
        apiConfigId: ApiModelConfigurationId,
        apiCredentialsId: ApiCredentialsId,
        modelId: String,
    ): com.browntowndev.enclave.application.port.inference.LlmInferencePort {
        seedApiAssignment(
            modelType = modelType,
            config =
                apiModelConfiguration(
                    id = apiConfigId,
                    apiCredentialsId = apiCredentialsId,
                    modelId = modelId,
                    displayName = "${provider.name} preset",
                ),
            credentials =
                apiCredentials(
                    id = apiCredentialsId,
                    provider = provider,
                    baseUrl =
                        when (provider) {
                            ApiProvider.OPENAI -> "https://api.openai.com/v1"
                            else -> provider.defaultBaseUrl()
                        },
                ),
        )
        return factory.withInferenceService(modelType) { it }
    }

    private fun <T> providerOf(value: T): Provider<T> =
        object : Provider<T> {
            override fun get(): T = value
        }

    @Test
    fun `withInferenceService routes PROVIDED assignment to proxy client under BYOK lock without BYOK or local services`() =
        runTest {
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.MAIN,
                    source = com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED,
                    providedModelId = "openai/gpt-5",
                ),
            )

            val service = factory.withInferenceService(ModelType.MAIN) { it }

            assertTrue(service is RustLoopInferenceService)
            assertEquals(listOf(InferenceType.BYOK), inferenceLockManager.acquiredTypes)
            assertTrue(openAiClientProvider.getClientRequests.isEmpty())
            assertTrue(anthropicClientProvider.getClientRequests.isEmpty())
            assertTrue(googleGenAiClientProvider.getClientRequests.isEmpty())
        }

    @Test
    fun `PROVIDED assignment without catalog model id is rejected at construction instead of falling back`() {
        // ENC-1148 invariant: PROVIDED requires a non-blank providedModelId,
        // enforced by DefaultModelAssignment.init, so an invalid assignment
        // can never reach the factory (which keeps its not-configured guard).
        val thrown =
            runCatching {
                DefaultModelAssignment(
                    modelType = ModelType.MAIN,
                    source = com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED,
                )
            }.exceptionOrNull()

        assertTrue(thrown is IllegalArgumentException, "expected IllegalArgumentException but was $thrown")
    }

    @Test
    fun `non-PROVIDED assignment carrying providedModelId is rejected at construction`() {
        val thrown =
            runCatching {
                DefaultModelAssignment(
                    modelType = ModelType.MAIN,
                    source = com.browntowndev.enclave.domain.model.inference.ModelSource.ON_DEVICE,
                    providedModelId = "openai/gpt-5",
                )
            }.exceptionOrNull()

        assertTrue(thrown is IllegalArgumentException, "expected IllegalArgumentException but was $thrown")
    }
}
