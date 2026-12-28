package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.NoopToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.usecase.inference.InferenceType
import com.browntowndev.enclave.application.util.FakeToolEnvelopeParserPort
import com.browntowndev.enclave.application.util.FakeToolStreamGatePort
import com.browntowndev.enclave.core.infrastructure.inference.InMemoryMonotonicToolActivationStore
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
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
    private val processThinkingTokens = FakeProcessThinkingTokensUseCase()
    private val llamaEngine = FakeLlamaEnginePort()
    private val llamaSessionManager = LlamaChatSessionManager(llamaEngine)
    private val conversationProvider: Provider<ConversationManagerPort> = providerOf(FakeConversationManager())
    private val inferenceLockManager = FakeInferenceLockManager()
    private val agentLoopPort = FakeAgentLoopPort()
    private val toolExecutor = FakeToolExecutor()
    private val embeddingEnginePort: EmbeddingEnginePort = FakeEmbeddingEngine()
    private val telemetry = FakeTelemetry()
    private val authManager =
        FakeAuthManager(AuthState.Authenticated(UserProfile("uid", null, null, null)))

    private lateinit var factory: InferenceFactoryImpl

    @BeforeEach
    fun setUp() {
        factory =
            InferenceFactoryImpl(
                modelIntegrityVerifier =
                    com.browntowndev.enclave.core.testing
                        .FakeModelFileIntegrityVerifier(),
                llamaInferenceFiles = FakeLlamaInferenceFiles(),
                defaultModelRepository = defaultModelRepository,
                localModelRepository = localModelRepository,
                activeModelProvider = activeModelProvider,
                apiModelRepository = apiModelRepository,
                processThinkingTokens = processThinkingTokens,
                llamaChatSessionManagerProvider = providerOf(llamaSessionManager),
                conversationManagerProvider = conversationProvider,
                inferenceLockManager = inferenceLockManager,
                toolExecutionEventPort = FakeToolExecutionEventPort(),
                agentLoopPort = agentLoopPort,
                toolExecutorPort = toolExecutor,
                toolEnvelopeParserPort = FakeToolEnvelopeParserPort(),
                toolStreamGatePort = FakeToolStreamGatePort(),
                telemetrySupport = testInferenceTelemetrySupport(),
                telemetry = telemetry,
                embeddingEnginePort = embeddingEnginePort,
                toolSearchResolverPort = FakeToolSearchResolverPort(),
                monotonicToolActivation = InMemoryMonotonicToolActivationStore(),
                toolSearchEmbeddingCache = NoopToolSearchEmbeddingCachePort,
                compactionSummarizer = CompactionSummarizerPort.Dummy,
                deviceMemoryProbe = DeviceMemoryProbePort.Permissive,
                providedTokenPort = FakeProvidedInferenceTokenPort(),
                providedEndpointPort = FakeProvidedEndpointsPort(),
                providedHttpClient = okhttp3.OkHttpClient(),
                observeAccountPresenceUseCase =
                    ObserveAccountPresenceUseCase(authManager, FakeSettingsPort()),
                buildLivingDocumentEditContextUseCase =
                    com.browntowndev.enclave.application.usecase.library.BuildLivingDocumentEditContextUseCase(
                        com.browntowndev.enclave.application.usecase.library.GetAttachedLibraryDocumentUseCase(
                            com.browntowndev.enclave.core.testing.FakeLibraryItemPort(),
                        ),
                        com.browntowndev.enclave.core.testing.FakeLibraryItemStatePort(),
                    ),
            )
    }

    @Test
    fun `withInferenceService reuses local service when same SHA-256 model requested by different ModelType`() =
        runTest {
            val assignmentFast =
                DefaultModelAssignment(modelType = ModelType.DEFAULT, localConfigId = LocalModelConfigurationId("config-fast"))
            val assignmentThinking =
                DefaultModelAssignment(modelType = ModelType.MAIN, localConfigId = LocalModelConfigurationId("config-thinking"))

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

            val first = factory.withInferenceService(ModelType.DEFAULT) { it }
            val second = factory.withInferenceService(ModelType.MAIN) { it }

            assertEquals(first, second)
        }

    @Test
    fun `withInferenceService unloads previous local engine when different local model requested`() =
        runTest {
            val assignmentFast = DefaultModelAssignment(modelType = ModelType.DEFAULT, localConfigId = LocalModelConfigurationId("config-1"))
            val assignmentThinking =
                DefaultModelAssignment(modelType = ModelType.MAIN, localConfigId = LocalModelConfigurationId("config-2"))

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

            val first = factory.withInferenceService(ModelType.DEFAULT) { it }
            val second = factory.withInferenceService(ModelType.MAIN) { it }

            assertNotSame(first, second)
        }

    @Test
    fun `withInferenceService recreates API service when preset model changes under same config`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.MAIN, apiConfigId = ApiModelConfigurationId("7"))
            var config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("7"),
                    modelId = "gpt-4o",
                    displayName = "Thinking preset",
                )
            val credentials =
                apiCredentials().copy(
                    credentialAlias =
                        com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                            .aliasFor("cred-1"),
                    encryptedApiKey = null,
                )

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))

            val first = factory.withInferenceService(ModelType.MAIN) { it }

            config = config.copy(modelId = "gpt-5")
            apiModelRepository.seedConfigurations(listOf(config))
            val second = factory.withInferenceService(ModelType.MAIN) { it }

            assertNotSame(first, second)
        }

    @Test
    fun `withInferenceService unloads local engine when switching to API model if no other role uses it`() =
        runTest {
            val localAssignment = DefaultModelAssignment(modelType = ModelType.DEFAULT, localConfigId = LocalModelConfigurationId("config-1"))
            val apiAssignment = DefaultModelAssignment(modelType = ModelType.DEFAULT, apiConfigId = ApiModelConfigurationId("7"))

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
            val credentials =
                apiCredentials().copy(
                    credentialAlias =
                        com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                            .aliasFor("cred-1"),
                    encryptedApiKey = null,
                )

            // First load local model
            defaultModelRepository.seed(localAssignment)
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("config-1"), asset)

            val localService = factory.withInferenceService(ModelType.DEFAULT) { it }

            // Then switch DEFAULT to API model
            defaultModelRepository.seed(apiAssignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))

            val apiService = factory.withInferenceService(ModelType.DEFAULT) { it }

            assertNotSame(localService, apiService)
        }

    @Test
    fun `withInferenceService keeps local engine when switching one role to API model if another role still uses it`() =
        runTest {
            val localAssignmentFast =
                DefaultModelAssignment(modelType = ModelType.DEFAULT, localConfigId = LocalModelConfigurationId("config-fast"))
            val localAssignmentThinking =
                DefaultModelAssignment(modelType = ModelType.MAIN, localConfigId = LocalModelConfigurationId("config-thinking"))
            val apiAssignmentThinking = DefaultModelAssignment(modelType = ModelType.MAIN, apiConfigId = ApiModelConfigurationId("7"))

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
            val credentials =
                apiCredentials().copy(
                    credentialAlias =
                        com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                            .aliasFor("cred-1"),
                    encryptedApiKey = null,
                )

            // Load local model for both DEFAULT and MAIN
            defaultModelRepository.seed(localAssignmentFast)
            defaultModelRepository.seed(localAssignmentThinking)
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("config-fast"), assetFast)
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("config-thinking"), assetThinking)

            val localServiceFast = factory.withInferenceService(ModelType.DEFAULT) { it }
            val localServiceThinking = factory.withInferenceService(ModelType.MAIN) { it }

            assertEquals(localServiceFast, localServiceThinking) // They share the same instance

            // Switch THINKING to API model
            defaultModelRepository.seed(apiAssignmentThinking)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))

            val apiServiceThinking = factory.withInferenceService(ModelType.MAIN) { it }

            assertNotSame(localServiceFast, apiServiceThinking)

            // DEFAULT should still return the same local instance
            val localServiceFastAfterSwitch = factory.withInferenceService(ModelType.DEFAULT) { it }
            assertEquals(localServiceFast, localServiceFastAfterSwitch)
        }

    @Test
    fun `withInferenceService injects EmbeddingEnginePort into RustLoop search coordinator`() =
        runTest {
            val assignment = DefaultModelAssignment(modelType = ModelType.MAIN, apiConfigId = ApiModelConfigurationId("9"))
            val config =
                apiModelConfiguration(
                    id = ApiModelConfigurationId("9"),
                    modelId = "openai/gpt-5.2:nitro",
                    displayName = "Router preset",
                )
            val credentials =
                apiCredentials(
                    provider = ApiProvider.OPENROUTER,
                ).copy(
                    credentialAlias =
                        com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                            .aliasFor("cred-1"),
                    encryptedApiKey = null,
                )

            defaultModelRepository.seed(assignment)
            apiModelRepository.seedConfigurations(listOf(config))
            apiModelRepository.seedCredentials(listOf(credentials))

            val service = factory.withInferenceService(ModelType.MAIN) { it }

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
    fun `withInferenceService rejects fal credentials for chat inference`() =
        runTest {
            val configId = ApiModelConfigurationId("fal-config")
            val credsId = ApiCredentialsId("fal-creds")
            defaultModelRepository.seed(
                DefaultModelAssignment(modelType = ModelType.MAIN, apiConfigId = configId),
            )
            apiModelRepository.seedConfigurations(
                listOf(
                    apiModelConfiguration(
                        id = configId,
                        apiCredentialsId = credsId,
                        modelId = "fal-ai/flux-pro/kontext",
                        displayName = "FAL preset",
                    ),
                ),
            )
            apiModelRepository.seedCredentials(
                listOf(
                    apiCredentials(id = credsId, provider = ApiProvider.FAL).copy(
                        credentialAlias =
                            com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                                .aliasFor("cred-fal"),
                        encryptedApiKey = null,
                    ),
                ),
            )

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.MAIN) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "$thrown")
            assertTrue(thrown?.message?.contains("cannot be used for chat yet") == true, thrown?.message)
        }

    @Test
    fun `withRawApiServiceForConfig rejects fal credentials for chat inference`() =
        runTest {
            val configId = ApiModelConfigurationId("fal-raw-config")
            val credsId = ApiCredentialsId("fal-raw-creds")
            apiModelRepository.seedConfigurations(
                listOf(
                    apiModelConfiguration(
                        id = configId,
                        apiCredentialsId = credsId,
                        modelId = "fal-ai/flux-pro/kontext",
                        displayName = "FAL preset",
                    ),
                ),
            )
            apiModelRepository.seedCredentials(listOf(apiCredentials(id = credsId, provider = ApiProvider.FAL)))

            val thrown =
                runCatching {
                    factory.withRawApiServiceForConfig(configId) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "$thrown")
            assertTrue(thrown?.message?.contains("must be stored in your BYOK vault") == true, thrown?.message)
        }

    @Test
    fun `vault rotation on the same credentials row yields a new proxy service carrying the new vault id`() =
        runTest {
            val configId = ApiModelConfigurationId("vault-config")
            val credsId = ApiCredentialsId("vault-creds")
            defaultModelRepository.seed(
                DefaultModelAssignment(modelType = ModelType.MAIN, apiConfigId = configId),
            )
            apiModelRepository.seedConfigurations(
                listOf(
                    apiModelConfiguration(
                        id = configId,
                        apiCredentialsId = credsId,
                        modelId = "gpt-5",
                        displayName = "Vault preset",
                    ),
                ),
            )

            fun vaultedCreds(vaultId: String) =
                apiCredentials(id = credsId, provider = ApiProvider.OPENAI).copy(
                    credentialAlias =
                        com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                            .aliasFor(vaultId),
                    encryptedApiKey = null,
                )
            apiModelRepository.seedCredentials(listOf(vaultedCreds("cred-1")))

            val first = factory.withInferenceService(ModelType.MAIN) { it }
            assertEquals("cred-1", vaultCredentialIdOf(first))

            apiModelRepository.seedCredentials(listOf(vaultedCreds("cred-2")))
            val second = factory.withInferenceService(ModelType.MAIN) { it }

            assertNotSame(first, second)
            assertEquals("cred-2", vaultCredentialIdOf(second))

            val third = factory.withInferenceService(ModelType.MAIN) { it }
            assertSame(second, third)
        }

    @Test
    fun `withRawApiServiceForConfig builds the BYOK proxy service for a vaulted credential`() =
        runTest {
            val configId = ApiModelConfigurationId("vault-raw-config")
            val credsId = ApiCredentialsId("vault-raw-creds")
            apiModelRepository.seedConfigurations(
                listOf(
                    apiModelConfiguration(
                        id = configId,
                        apiCredentialsId = credsId,
                        modelId = "gpt-5",
                        displayName = "Vault preset",
                    ),
                ),
            )
            apiModelRepository.seedCredentials(
                listOf(
                    apiCredentials(id = credsId, provider = ApiProvider.OPENAI).copy(
                        credentialAlias =
                            com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                                .aliasFor("cred-9"),
                        encryptedApiKey = null,
                    ),
                ),
            )

            val service = factory.withRawApiServiceForConfig(configId) { it }

            assertTrue(service is ByokProxyInferenceServiceImpl, "$service")
            assertEquals("cred-9", vaultCredentialIdOf(service))
        }

    @Test
    fun `withRawApiServiceForConfig rejects a vaulted Anthropic credential with the dedicated mismatch`() =
        runTest {
            val configId = ApiModelConfigurationId("vault-raw-anthropic-config")
            val credsId = ApiCredentialsId("vault-raw-anthropic-creds")
            apiModelRepository.seedConfigurations(
                listOf(
                    apiModelConfiguration(
                        id = configId,
                        apiCredentialsId = credsId,
                        modelId = "claude-sonnet-4-5",
                        displayName = "Vault Anthropic preset",
                    ),
                ),
            )
            apiModelRepository.seedCredentials(
                listOf(
                    apiCredentials(id = credsId, provider = ApiProvider.ANTHROPIC).copy(
                        credentialAlias =
                            com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                                .aliasFor("cred-7"),
                        encryptedApiKey = null,
                    ),
                ),
            )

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
                    ).copy(
                        credentialAlias =
                            com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                                .aliasFor("cred-1"),
                        encryptedApiKey = null,
                    ),
                ),
            )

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
                    factory.withInferenceService(ModelType.DEFAULT) { it }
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
                    factory.withInferenceService(ModelType.DEFAULT) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertEquals("No default assignment for DEFAULT", thrown?.message)
        }

    @Test
    fun `withInferenceService fails explicitly when assignment has no local or API config`() =
        runTest {
            defaultModelRepository.seed(
                DefaultModelAssignment(modelType = ModelType.DEFAULT),
            )

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.DEFAULT) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertEquals("No local or API config assigned for DEFAULT", thrown?.message)
        }

    @Test
    fun `withInferenceService fails loudly with vault telemetry instead of misleading no-config error when credential is not vaulted`() =
        runTest {
            withRecordingDebugLog { logging ->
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
                        modelType = ModelType.DEFAULT,
                        apiConfigId = apiConfig.id,
                    ),
                )

                val thrown =
                    runCatching {
                        factory.withInferenceService(ModelType.DEFAULT) { it }
                    }.exceptionOrNull()

                assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
                assertTrue(
                    thrown?.message?.contains("must be stored in your BYOK vault") == true,
                    "Expected explicit vault-required message, got: ${thrown?.message}",
                )
                assertTrue(
                    logging.errorCalls.any { it.second.contains("Assignment mismatch: device API key cannot drive cloud chat") },
                )
                val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
                assertEquals("inference.assignment_resolve", outcome.operationName.value)
                assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
                assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
                assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
            }
        }

    @Test
    fun `withInferenceService fails loudly with resource-not-found telemetry when API config is missing`() =
        runTest {
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.DEFAULT,
                    apiConfigId = ApiModelConfigurationId("missing-api-config"),
                ),
            )

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.DEFAULT) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertEquals("Assigned API model configuration for DEFAULT could not be found.", thrown?.message)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("inference.assignment_resolve", outcome.operationName.value)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
        }

    @Test
    fun `withInferenceService logs warning without terminal failure telemetry when falling back to local config`() =
        runTest {
            withRecordingDebugLog { logging ->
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
                        modelType = ModelType.DEFAULT,
                        localConfigId = localConfigId,
                        apiConfigId = apiConfig.id,
                    ),
                )

                val service = factory.withInferenceService(ModelType.DEFAULT) { it }

                assertTrue(service is RustLoopInferenceService)
                assertTrue(telemetry.emittedEvents.filterIsInstance<OperationOutcome>().isEmpty())
                assertTrue(
                    logging.warningCalls.any { (_, message) ->
                        message.contains("Assignment mismatch: device API key cannot drive cloud chat") &&
                            message.contains("falling back to assigned local configuration")
                    },
                )
            }
        }

    @Test
    fun `withInferenceService fails loudly with specific mismatch telemetry when VISION credential is not vaulted`() =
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
                thrown?.message?.contains("must be stored in your BYOK vault") == true,
                "Expected explicit vault-required message for VISION, got: ${thrown?.message}",
            )
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("inference.assignment_resolve", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
        }

    @Test
    fun `withInferenceService fails explicitly when local asset is missing for assignment`() =
        runTest {
            val localConfigId = LocalModelConfigurationId("missing-asset-config")
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.DEFAULT,
                    localConfigId = localConfigId,
                ),
            )

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.DEFAULT) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException, "expected InferenceModelNotConfiguredException but was $thrown")
            assertEquals("No asset found for config $localConfigId (DEFAULT)", thrown?.message)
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

            val first = factory.withInferenceService(ModelType.MAIN) { it }
            val second = factory.withInferenceService(ModelType.MAIN) { it }

            assertSame(first, second)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService closes previous local engine when slot model changes`() =
        runTest {
            val configId1 = LocalModelConfigurationId("config-1")
            val configId2 = LocalModelConfigurationId("config-2")

            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.DEFAULT, localConfigId = configId1))
            localModelRepository.seedAssetForConfig(configId1, localAsset(sha256 = "11111"))

            val first = factory.withInferenceService(ModelType.DEFAULT) { it }
            val unloadsAfterFirst = llamaEngine.unloadCount

            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.DEFAULT, localConfigId = configId2))
            localModelRepository.seedAssetForConfig(configId2, localAsset(sha256 = "22222", fileName = "model2.gguf", id = "2"))
            val second = factory.withInferenceService(ModelType.DEFAULT) { it }

            assertNotSame(first, second)
            assertEquals(unloadsAfterFirst + 1, llamaEngine.unloadCount)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService does not close shared local engine still used by another slot`() =
        runTest {
            val configFast = LocalModelConfigurationId("config-fast")
            val configThinking = LocalModelConfigurationId("config-thinking")

            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.DEFAULT, localConfigId = configFast))
            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.MAIN, localConfigId = configThinking))
            localModelRepository.seedAssetForConfig(configFast, localAsset(sha256 = "12345"))
            localModelRepository.seedAssetForConfig(configThinking, localAsset(sha256 = "12345"))

            val fast = factory.withInferenceService(ModelType.DEFAULT) { it }
            val thinking = factory.withInferenceService(ModelType.MAIN) { it }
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

            val apiService = factory.withInferenceService(ModelType.MAIN) { it }

            assertNotSame(fast, apiService)
            assertEquals(unloadsBeforeSwitch, llamaEngine.unloadCount)
            assertSame(fast, factory.withInferenceService(ModelType.DEFAULT) { it })
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService releases lock when service resolution fails`() =
        runTest {
            val localConfigId = LocalModelConfigurationId("missing-asset-config")
            defaultModelRepository.seed(
                DefaultModelAssignment(
                    modelType = ModelType.DEFAULT,
                    localConfigId = localConfigId,
                ),
            )

            val thrown =
                runCatching {
                    factory.withInferenceService(ModelType.DEFAULT) { it }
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
                    factory.withInferenceService(ModelType.DEFAULT) {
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
    fun `characterization - withInferenceService reuses local llama service on equal config`() =
        runTest {
            val configId = LocalModelConfigurationId("config-llama-reuse")

            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.DEFAULT, localConfigId = configId))
            localModelRepository.seedAssetForConfig(configId, localAsset(sha256 = "aaaaa"))

            val first = factory.withInferenceService(ModelType.DEFAULT) { it }
            val second = factory.withInferenceService(ModelType.DEFAULT) { it }

            assertSame(first, second)
        }

    @Test
    @Tag("characterization")
    fun `characterization - withInferenceService builds unwrapped LiteRt service for non-gguf local model`() =
        runTest {
            val configId = LocalModelConfigurationId("config-litert")

            defaultModelRepository.seed(DefaultModelAssignment(modelType = ModelType.DEFAULT, localConfigId = configId))
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(sha256 = "bbbbb", fileName = "model.tflite", id = "3"),
            )

            val service = factory.withInferenceService(ModelType.DEFAULT) { it }

            assertTrue(service is LiteRtInferenceServiceImpl)
            assertFalse(service is RustLoopInferenceService)
        }

    private suspend fun seedApiAssignment(
        modelType: ModelType = ModelType.MAIN,
        config: ApiModelConfiguration =
            apiModelConfiguration(
                id = ApiModelConfigurationId("7"),
                modelId = "gpt-4o",
                displayName = "Thinking preset",
            ),
        credentials: ApiCredentials =
            apiCredentials().copy(
                credentialAlias =
                    com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                        .aliasFor("cred-1"),
                encryptedApiKey = null,
            ),
    ) {
        defaultModelRepository.seed(
            DefaultModelAssignment(modelType = modelType, apiConfigId = config.id),
        )
        apiModelRepository.seedConfigurations(listOf(config))
        apiModelRepository.seedCredentials(listOf(credentials))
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
    @Test
    fun `withProvidedServiceForModel builds a fresh service and acquires and releases the BYOK lock on each call`() =
        runTest {
            val configId = ProvidedModelConfigurationId("openai/gpt-5")
            var captured: com.browntowndev.enclave.application.port.inference.LlmInferencePort? = null

            val first =
                factory.withProvidedServiceForModel(configId) { service ->
                    captured = service
                    service.setHistory(listOf(ChatMessage(role = Role.USER, content = "hi")))
                    service
                }

            // closeSession ran in the finally after the block: the wrapped
            // service cleared the history the block installed.
            assertHistoryCleared(first)

            val second = factory.withProvidedServiceForModel(configId) { it }

            assertNotSame(first, second)
            assertSame(first, captured)
            assertEquals(listOf(InferenceType.BYOK, InferenceType.BYOK), inferenceLockManager.acquiredTypes)
            assertEquals(listOf(InferenceType.BYOK, InferenceType.BYOK), inferenceLockManager.releasedTypes)
        }

    @Test
    fun `withProvidedServiceForModel throws InferenceBusyException and does not run the block when the lock is busy`() =
        runTest {
            inferenceLockManager.acquireResult = false
            var blockRan = false

            val thrown =
                runCatching {
                    factory.withProvidedServiceForModel(ProvidedModelConfigurationId("openai/gpt-5")) { service ->
                        blockRan = true
                        service
                    }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceBusyException, "$thrown")
            assertFalse(blockRan)
            assertEquals(listOf(InferenceType.BYOK), inferenceLockManager.acquiredTypes)
            assertTrue(inferenceLockManager.releasedTypes.isEmpty())
        }

    @Test
    fun `withProvidedServiceForModel releases the lock and closes the service when the block throws`() =
        runTest {
            val configId = ProvidedModelConfigurationId("openai/gpt-5")
            val boom = RuntimeException("boom")
            var captured: com.browntowndev.enclave.application.port.inference.LlmInferencePort? = null

            val thrown =
                runCatching {
                    factory.withProvidedServiceForModel(configId) { service ->
                        captured = service
                        service.setHistory(listOf(ChatMessage(role = Role.USER, content = "hi")))
                        throw boom
                    }
                }.exceptionOrNull()

            assertSame(boom, thrown)
            assertEquals(listOf(InferenceType.BYOK), inferenceLockManager.acquiredTypes)
            assertEquals(listOf(InferenceType.BYOK), inferenceLockManager.releasedTypes)
            assertHistoryCleared(captured)

            // The lock is free again: the next acquire succeeds.
            val next = factory.withProvidedServiceForModel(configId) { it }
            assertTrue(next is RustLoopInferenceService)
            assertEquals(listOf(InferenceType.BYOK, InferenceType.BYOK), inferenceLockManager.releasedTypes)
        }

    @Test
    fun `withInferenceService refuses cloud-only default assignment without an account`() =
        runTest {
            authManager.setAuthState(AuthState.Unauthenticated)
            val assignment =
                DefaultModelAssignment(
                    modelType = ModelType.MAIN,
                    apiConfigId = ApiModelConfigurationId("cfg-api-1"),
                )
            defaultModelRepository.seed(assignment)

            val thrown =
                runCatching { factory.withInferenceService(ModelType.MAIN) { it } }
                    .exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException)
        }

    @Test
    fun `withInferenceService falls back to local config without an account`() =
        runTest {
            authManager.setAuthState(AuthState.Unauthenticated)
            val assignment =
                DefaultModelAssignment(
                    modelType = ModelType.MAIN,
                    localConfigId = LocalModelConfigurationId("config-local"),
                    apiConfigId = ApiModelConfigurationId("cfg-api-1"),
                )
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
            defaultModelRepository.seed(assignment)
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("config-local"), asset)

            val service = factory.withInferenceService(ModelType.MAIN) { it }

            assertTrue(service != null)
        }

    @Test
    fun `withApiServiceForConfig refuses cloud override without an account`() =
        runTest {
            authManager.setAuthState(AuthState.Unauthenticated)

            val thrown =
                runCatching {
                    factory.withApiServiceForConfig(ApiModelConfigurationId("cfg-api-1")) { it }
                }.exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException)
            assertEquals("Cloud models are unavailable without an account.", thrown?.message)
        }

    @Test
    fun `withProvidedServiceForModel refuses cloud execution without an account`() =
        runTest {
            authManager.setAuthState(AuthState.Unauthenticated)
            val configId =
                com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId("openai/gpt-5")

            val thrown =
                runCatching { factory.withProvidedServiceForModel(configId) { it } }
                    .exceptionOrNull()

            assertTrue(thrown is InferenceModelNotConfiguredException)
            assertEquals("Cloud models are unavailable without an account.", thrown?.message)
        }

    // closeSession must clear the wrapped service history, so a closed
    // service retains no conversation between provided-service calls.
    private fun assertHistoryCleared(service: com.browntowndev.enclave.application.port.inference.LlmInferencePort?) {
        val historyField = RustLoopInferenceService::class.java.getDeclaredField("conversationHistory")
        historyField.isAccessible = true
        assertTrue((historyField.get(service) as List<*>).isEmpty())
    }
}
