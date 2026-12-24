package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.application.port.repository.ByokEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.LocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeGpuCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** ENC-1045: SetDefault guard rejects BYOK/local targets disabled in their own sets. */
class SetDefaultByokLocalEnabledTest {
    private val defaultPort = FakeDefaultModelPort()

    private fun apiPort(): FakeApiModelPort =
        FakeApiModelPort().apply {
            seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("cred-or"),
                        displayName = "OpenRouter",
                        provider = ApiProvider.OPENROUTER,
                        credentialAlias = "openrouter",
                    ),
                    ApiCredentials(
                        id = ApiCredentialsId("cred-oai"),
                        displayName = "OpenAI",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = "openai",
                    ),
                ),
            )
            seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-or-1"),
                        apiCredentialsId = ApiCredentialsId("cred-or"),
                        modelId = "openai/gpt-5",
                        displayName = "OR",
                    ),
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-oai-1"),
                        apiCredentialsId = ApiCredentialsId("cred-oai"),
                        modelId = "gpt-4o",
                        displayName = "OAI",
                    ),
                ),
            )
        }

    private fun build(
        byokPort: FakeByokEnabledModelsPort = FakeByokEnabledModelsPort(),
        localPort: FakeLocalEnabledModelsPort = FakeLocalEnabledModelsPort(),
    ): SetDefaultModelUseCaseImpl =
        SetDefaultModelTestFixture(enabledModelsGuard = EnabledModelsGuard(FakeEnabledModelsPort(EnabledModelsState()))).apply {
            defaultModelRepository = defaultPort
            apiModelRepository = apiPort()
            byokEnabledModelsPort = byokPort
            localEnabledModelsPort = localPort
            byokEnabledModelsGuard = ByokEnabledModelsGuard(byokPort)
            localEnabledModelsGuard = LocalEnabledModelsGuard(localPort)
        }.build()

    @Test
    fun `byok seeded disabled OpenRouter config is rejected`() =
        runTest {
            val useCase =
                build(
                    byokPort =
                        FakeByokEnabledModelsPort(
                            ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-2"), isSeeded = true),
                        ),
                )

            val outcome = useCase(ModelType.MAIN, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-or-1")))

            assertTrue(outcome is SetDefaultModelOutcome.InvalidAssignment)
            assertNull(defaultPort.getDefault(ModelType.MAIN)?.apiConfigId)
        }

    @Test
    fun `byok unseeded admits any OpenRouter config`() =
        runTest {
            val outcome =
                build()(ModelType.MAIN, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-or-1")))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
        }

    @Test
    fun `byok seeded enabled OpenRouter config is admitted`() =
        runTest {
            val useCase =
                build(
                    byokPort =
                        FakeByokEnabledModelsPort(
                            ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-1"), isSeeded = true),
                        ),
                )

            val outcome = useCase(ModelType.MAIN, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-or-1")))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
        }

    @Test
    fun `byok seeded set does not gate non-OpenRouter configs`() =
        runTest {
            val useCase =
                build(
                    byokPort =
                        FakeByokEnabledModelsPort(
                            ByokEnabledModelsState(enabledConfigIds = emptySet(), isSeeded = true),
                        ),
                )

            val outcome = useCase(ModelType.MAIN, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-oai-1")))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
        }

    @Test
    fun `local seeded disabled config is rejected`() =
        runTest {
            val useCase =
                build(
                    localPort =
                        FakeLocalEnabledModelsPort(
                            LocalEnabledModelsState(enabledConfigIds = setOf("loc-2"), isSeeded = true),
                        ),
                )

            val outcome = useCase(ModelType.DEFAULT, DefaultModelTarget.Local(LocalModelConfigurationId("loc-1")))

            assertTrue(outcome is SetDefaultModelOutcome.InvalidAssignment)
            assertNull(defaultPort.getDefault(ModelType.DEFAULT)?.localConfigId)
        }

    @Test
    fun `local unseeded admits any config`() =
        runTest {
            val outcome =
                build()(ModelType.DEFAULT, DefaultModelTarget.Local(LocalModelConfigurationId("loc-1")))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
        }

    @Test
    fun `local seeded enabled config is admitted`() =
        runTest {
            val useCase =
                build(
                    localPort =
                        FakeLocalEnabledModelsPort(
                            LocalEnabledModelsState(enabledConfigIds = setOf("loc-1"), isSeeded = true),
                        ),
                )

            val outcome = useCase(ModelType.DEFAULT, DefaultModelTarget.Local(LocalModelConfigurationId("loc-1")))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
        }

    @Test
    fun `api config vanishing inside the lock is rejected with no default written`() =
        runTest {
            val apiPort = apiPort()
            val vanishingPort =
                VanishingByokPort(FakeByokEnabledModelsPort()) {
                    apiPort.seedConfigurations(emptyList())
                }
            val useCase =
                SetDefaultModelTestFixture(enabledModelsGuard = EnabledModelsGuard(FakeEnabledModelsPort(EnabledModelsState()))).apply {
                    defaultModelRepository = defaultPort
                    apiModelRepository = apiPort
                    byokEnabledModelsGuard = ByokEnabledModelsGuard(vanishingPort)
                    localEnabledModelsGuard = LocalEnabledModelsGuard(FakeLocalEnabledModelsPort())
                }.build()

            val outcome = useCase(ModelType.MAIN, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-or-1")))

            assertEquals(
                SetDefaultModelOutcome.MissingApiConfiguration(
                    "Chat slot requires a valid API model configuration.",
                ),
                outcome,
            )
            assertNull(defaultPort.getDefault(ModelType.MAIN)?.apiConfigId)
        }

    @Test
    fun `local model vanishing inside the lock is rejected with no default written`() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.SD15_CONFIG_ID)
            val localModelPort =
                FakeLocalModelPort().apply {
                    seedAssetForConfig(
                        configId,
                        localImageAsset(configId, LocalImageGenerationModelRegistry.SD15_QNN_SHA256),
                    )
                }
            val vanishingPort =
                VanishingLocalPort(FakeLocalEnabledModelsPort()) {
                    localModelPort.clearAll()
                }
            val useCase =
                SetDefaultModelTestFixture(enabledModelsGuard = EnabledModelsGuard(FakeEnabledModelsPort(EnabledModelsState()))).apply {
                    defaultModelRepository = defaultPort
                    apiModelRepository = apiPort()
                    localModelRepository = localModelPort
                    gpuCapabilityPort = FakeGpuCapability().apply { localImageGenerationSupported = true }
                    modelPackVerifierPort =
                        FakeModelPackVerifierPort().apply {
                            completenessByPackId[ModelPackTestFixtures.PACK_ID] =
                                ModelPackCompleteness(
                                    packId = ModelPackTestFixtures.PACK_ID,
                                    installedCount = 1,
                                    totalCount = 1,
                                    isComplete = true,
                                    members = emptyList(),
                                )
                        }
                    byokEnabledModelsGuard = ByokEnabledModelsGuard(FakeByokEnabledModelsPort())
                    localEnabledModelsGuard = LocalEnabledModelsGuard(vanishingPort)
                }.build()

            val outcome = useCase(ModelType.IMAGE_GENERATION, DefaultModelTarget.Local(configId))

            assertEquals(
                SetDefaultModelOutcome.MissingLocalModel(
                    "Image generation slot requires a registered local model configuration.",
                ),
                outcome,
            )
            assertNull(defaultPort.getDefault(ModelType.IMAGE_GENERATION)?.localConfigId)
        }

    @Test
    fun `pack flipping incomplete inside the lock clears declined decision`() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.SD15_CONFIG_ID)
            val localModelPort =
                FakeLocalModelPort().apply {
                    seedAssetForConfig(
                        configId,
                        localImageAsset(configId, LocalImageGenerationModelRegistry.SD15_QNN_SHA256),
                    )
                }
            val verifier =
                FakeModelPackVerifierPort().apply {
                    completenessByPackId[ModelPackTestFixtures.PACK_ID] =
                        ModelPackCompleteness(
                            packId = ModelPackTestFixtures.PACK_ID,
                            installedCount = 1,
                            totalCount = 1,
                            isComplete = true,
                            members = emptyList(),
                        )
                }
            val decisionPort = FakeOptionalPackDecisionPort()
            val flippingPort =
                VanishingLocalPort(FakeLocalEnabledModelsPort()) {
                    verifier.completenessByPackId[ModelPackTestFixtures.PACK_ID] =
                        ModelPackCompleteness(
                            packId = ModelPackTestFixtures.PACK_ID,
                            installedCount = 0,
                            totalCount = 1,
                            isComplete = false,
                            members = emptyList(),
                        )
                }
            val useCase =
                SetDefaultModelTestFixture(enabledModelsGuard = EnabledModelsGuard(FakeEnabledModelsPort(EnabledModelsState()))).apply {
                    defaultModelRepository = defaultPort
                    apiModelRepository = apiPort()
                    localModelRepository = localModelPort
                    gpuCapabilityPort = FakeGpuCapability().apply { localImageGenerationSupported = true }
                    modelPackVerifierPort = verifier
                    optionalPackDecisionPort = decisionPort
                    byokEnabledModelsGuard = ByokEnabledModelsGuard(FakeByokEnabledModelsPort())
                    localEnabledModelsGuard = LocalEnabledModelsGuard(flippingPort)
                }.build()
            decisionPort.setDecision(ModelPackTestFixtures.PACK_ID, OptionalPackDecision.DECLINED)

            val outcome = useCase(ModelType.IMAGE_GENERATION, DefaultModelTarget.Local(configId))

            assertTrue(outcome is SetDefaultModelOutcome.PackNotComplete)
            assertEquals(
                OptionalPackDecision.NOT_CHOSEN,
                decisionPort.getDecision(ModelPackTestFixtures.PACK_ID),
            )
            assertNull(defaultPort.getDefault(ModelType.IMAGE_GENERATION)?.localConfigId)
        }

    private fun localImageAsset(
        configId: LocalModelConfigurationId,
        sha256: String,
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("local-model"),
                    displayName = "Local Model",
                    huggingFaceModelName = "local/model",
                    remoteFileName = "model.gguf",
                    localFileName = "model.gguf",
                    sha256 = sha256,
                    sizeInBytes = 100L,
                    modelFileFormat = ModelFileFormat.GGUF,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = configId,
                        localModelId = LocalModelId("local-model"),
                        displayName = "Default",
                        maxTokens = 512,
                        contextWindow = 4096,
                        temperature = 0.7,
                        topP = 0.95,
                        topK = 40,
                        repetitionPenalty = 1.0,
                        systemPrompt = "",
                    ),
                ),
        )

    /** Byok port whose [getState] runs [onGetState] first, simulating a config deleted mid-assignment. */
    private class VanishingByokPort(
        private val delegate: FakeByokEnabledModelsPort,
        private val onGetState: () -> Unit,
    ) : ByokEnabledModelsPort {
        override fun observeState(): Flow<ByokEnabledModelsState> = delegate.observeState()

        override suspend fun getState(): ByokEnabledModelsState {
            onGetState()
            return delegate.getState()
        }

        override suspend fun setModelEnabled(
            configId: String,
            enabled: Boolean,
            unseededBaselineIds: Set<String>,
        ) = delegate.setModelEnabled(configId, enabled, unseededBaselineIds)

        override suspend fun clear() = delegate.clear()
    }

    /** Local port whose [getState] runs [onGetState] first, simulating a model deleted mid-assignment. */
    private class VanishingLocalPort(
        private val delegate: FakeLocalEnabledModelsPort,
        private val onGetState: suspend () -> Unit,
    ) : LocalEnabledModelsPort {
        override fun observeState(): Flow<LocalEnabledModelsState> = delegate.observeState()

        override suspend fun getState(): LocalEnabledModelsState {
            onGetState()
            return delegate.getState()
        }

        override suspend fun setModelEnabled(
            configId: String,
            enabled: Boolean,
            unseededBaselineIds: Set<String>,
        ) = delegate.setModelEnabled(configId, enabled, unseededBaselineIds)

        override suspend fun clear() = delegate.clear()
    }
}
