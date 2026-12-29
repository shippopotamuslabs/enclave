package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.util.FakeToolEnvelopeParserPort
import com.browntowndev.enclave.application.util.FakeToolStreamGatePort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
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
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ByokModelOnPresetInferenceTest {
    private val defaultModelRepository = FakeDefaultModelPort()
    private val apiModelRepository = FakeApiModelPort()
    private val inferenceLockManager = FakeInferenceLockManager()
    private val telemetryEventPort = FakeTelemetryEventPort()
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
                localModelRepository = FakeLocalModelPort(),
                activeModelProvider = FakeActiveModelProvider(),
                apiModelRepository = apiModelRepository,
                processThinkingTokens = FakeProcessThinkingTokensUseCase(),
                llamaChatSessionManagerProvider =
                    providerOf(
                        com.browntowndev.enclave.core.infrastructure.inference.llama
                            .LlamaChatSessionManager(FakeLlamaEnginePort()),
                    ),
                conversationManagerProvider = providerOf(FakeConversationManager()),
                loggingPort = FakeLoggingPort(),
                inferenceLockManager = inferenceLockManager,
                toolExecutionEventPort = FakeToolExecutionEventPort(),
                agentLoopPort = FakeAgentLoopPort(),
                toolExecutorPort = FakeToolExecutor(),
                toolEnvelopeParserPort =
                    FakeToolEnvelopeParserPort(),
                toolStreamGatePort =
                    FakeToolStreamGatePort(),
                telemetrySupport = testInferenceTelemetrySupport(),
                telemetryEventPort = telemetryEventPort,
                emitOperationOutcomeUseCase = EmitOperationOutcomeUseCase(telemetryEventPort),
                embeddingEnginePort = FakeEmbeddingEngine(),
                toolSearchResolverPort = FakeToolSearchResolverPort(),
                monotonicToolActivation =
                    InMemoryMonotonicToolActivationStore(),
                toolSearchEmbeddingCache =
                    com.browntowndev.enclave.application.port.inference.NoopToolSearchEmbeddingCachePort,
                compactionSummarizer =
                    com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort.Dummy,
                deviceMemoryProbe =
                    com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort.Permissive,
                providedTokenPort = FakeProvidedInferenceTokenPort(),
                providedEndpointPort = FakeProvidedEndpointsPort(),
                providedHttpClient = okhttp3.OkHttpClient(),
                observeAccountPresenceUseCase =
                    ObserveAccountPresenceUseCase(
                        FakeAuthManager(AuthState.Authenticated(UserProfile("uid", null, null, null))),
                        FakeSettingsPort(),
                    ),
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
    fun `SCN-INFERENCE-001 Factory Uses Config Model For OpenAI`() =
        runTest {
            val configId = ApiModelConfigurationId("cfg-primary")
            val credId = ApiCredentialsId("cred-1")
            defaultModelRepository.seed(
                DefaultModelAssignment(modelType = ModelType.MAIN, apiConfigId = configId),
            )
            apiModelRepository.seedConfigurations(listOf(apiConfiguration(modelId = "gpt-4o", credId = credId).copy(id = configId)))
            apiModelRepository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = credId,
                        displayName = "OpenAI",
                        provider = ApiProvider.OPENAI,
                        baseUrl = "https://api.openai.com/v1",
                        credentialAlias =
                            com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                                .aliasFor("cred-1"),
                    ),
                ),
            )

            factory.withInferenceService(ModelType.MAIN) { }

            assertEquals("gpt-4o", readActiveApiModelId())
        }

    @Test
    fun `SCN-MUT-003 Inference Factory Must Not Read Credential Model`() =
        runTest {
            val configId = ApiModelConfigurationId("cfg-primary")
            val credId = ApiCredentialsId("cred-1")
            defaultModelRepository.seed(
                DefaultModelAssignment(modelType = ModelType.MAIN, apiConfigId = configId),
            )
            apiModelRepository.seedConfigurations(listOf(apiConfiguration(modelId = "gpt-4o", credId = credId).copy(id = configId)))
            apiModelRepository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = credId,
                        displayName = "OpenAI",
                        provider = ApiProvider.OPENAI,
                        baseUrl = "https://api.openai.com/v1",
                        credentialAlias =
                            com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
                                .aliasFor("cred-1"),
                    ),
                ),
            )

            factory.withInferenceService(ModelType.MAIN) { }

            assertEquals("gpt-4o", readActiveApiModelId())
        }

    private fun apiConfiguration(
        modelId: String,
        credId: ApiCredentialsId,
    ): ApiModelConfiguration =
        ApiModelConfiguration(
            id = ApiModelConfigurationId("cfg"),
            apiCredentialsId = credId,
            modelId = modelId,
            displayName = "Preset",
        )

    private fun readActiveApiModelId(): String {
        val cacheField = InferenceFactoryImpl::class.java.getDeclaredField("activeCache")
        cacheField.isAccessible = true
        val cache = cacheField.get(factory)
        val identitiesField = cache.javaClass.getDeclaredField("activeIdentities")
        identitiesField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val identities = identitiesField.get(cache) as Map<ModelType, Any>
        val identity = identities.getValue(ModelType.MAIN)
        return identityModelId(identity)
    }

    private fun <T> providerOf(value: T): javax.inject.Provider<T> =
        object : javax.inject.Provider<T> {
            override fun get(): T = value
        }

    private fun identityModelId(identity: Any): String {
        val field = identity.javaClass.getDeclaredField("modelId")
        field.isAccessible = true
        return field.get(identity) as String
    }
}
