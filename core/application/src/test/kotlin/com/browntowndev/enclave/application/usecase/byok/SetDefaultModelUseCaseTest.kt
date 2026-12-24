package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeQnnModelDirectoryPort
import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.application.usecase.media.LocalStableDiffusionTargetResolver
import com.browntowndev.enclave.application.usecase.media.SelectLocalImageGenerationBackendUseCase
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeGpuCapability
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeUtilityModelFile
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.config.RemoteModelAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import com.browntowndev.enclave.application.port.media.LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class SetDefaultModelUseCaseTest {
    private lateinit var repository: FakeDefaultModelPort
    private lateinit var apiModelRepository: FakeApiModelPort
    private lateinit var localModelRepository: FakeLocalModelPort
    private lateinit var modelPackVerifier: FakeModelPackVerifierPort
    private lateinit var gpuCapabilityPort: FakeGpuCapability
    private lateinit var capabilityPort: FakeLocalImageGenerationCapability
    private lateinit var localStableDiffusionTargetResolver: FakeLocalStableDiffusionTargetResolver
    private lateinit var modelConfigFetcher: FakeModelConfigFetcher
    private lateinit var optionalPackDecisionPort: FakeOptionalPackDecisionPort
    private lateinit var enabledModelsPort: FakeEnabledModelsPort
    private lateinit var enabledModelsGuard: EnabledModelsGuard
    private lateinit var useCase: SetDefaultModelUseCase

    @BeforeEach
    fun setUp() {
        repository = FakeDefaultModelPort()
        apiModelRepository = FakeApiModelPort()
        localModelRepository = FakeLocalModelPort()
        modelPackVerifier = FakeModelPackVerifierPort()
        gpuCapabilityPort = FakeGpuCapability()
        capabilityPort = FakeLocalImageGenerationCapability()
        localStableDiffusionTargetResolver = FakeLocalStableDiffusionTargetResolver()
        modelConfigFetcher =
            FakeModelConfigFetcher().apply {
                persistedCatalogResult = Result.success(ModelPackTestFixtures.parsedCatalog())
            }
        val resolveModelCatalog = ResolveModelCatalogUseCase(modelConfigFetcher)
        gpuCapabilityPort.localImageGenerationSupported = true
        optionalPackDecisionPort = FakeOptionalPackDecisionPort()
        enabledModelsPort = FakeEnabledModelsPort()
        enabledModelsGuard = EnabledModelsGuard(enabledModelsPort)
        capabilityPort.capabilities =
            LocalImageGenerationCapabilities(
                npuAvailable = LocalImageGenTriState.YES,
                sd15NpuSupported = LocalImageGenTriState.YES,
                sd15CpuSupported = LocalImageGenTriState.NO,
                sdxlNpuSupported = LocalImageGenTriState.NO,
                recommendedBackend = LocalImageGenerationBackendKind.QNN_NPU,
                recommendedModelId = LocalImageGenerationModelId.SD15_QNN,
                diagnostics = emptyList(),
            )
        useCase = createSetDefaultUseCase(resolveModelCatalog = resolveModelCatalog)
    }

    private fun createSetDefaultUseCase(
        resolveModelCatalog: ResolveModelCatalogUseCase,
        decisionPort: com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort = optionalPackDecisionPort,
    ): SetDefaultModelUseCase =
        SetDefaultModelTestFixture(enabledModelsGuard = enabledModelsGuard).apply {
            defaultModelRepository = repository
            apiModelRepository = this@SetDefaultModelUseCaseTest.apiModelRepository
            localModelRepository = this@SetDefaultModelUseCaseTest.localModelRepository
            modelPackVerifierPort = modelPackVerifier
            this.resolveModelCatalog = resolveModelCatalog
            gpuCapabilityPort = this@SetDefaultModelUseCaseTest.gpuCapabilityPort
            capabilityPort = this@SetDefaultModelUseCaseTest.capabilityPort
            localStableDiffusionTargetResolver = this@SetDefaultModelUseCaseTest.localStableDiffusionTargetResolver
            optionalPackDecisionPort = decisionPort
        }.build()

    @Test
    fun `set DEFAULT slot to API source`() =
        runTest {
            // ENC-654: DEFAULT is chat-validated like MAIN, so seed a
            // chat-capable API configuration instead of relying on the
            // former unchecked FAST path.
            val credId = ApiCredentialsId("cred-5")
            apiModelRepository.seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("5"),
                        apiCredentialsId = credId,
                        modelId = "gpt-5",
                        displayName = "GPT-5",
                    ),
                ),
            )
            apiModelRepository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = credId,
                        displayName = "OpenAI",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = "openai-alias",
                    ),
                ),
            )
            val outcome = useCase(ModelType.DEFAULT, target = DefaultModelTarget.Api(ApiModelConfigurationId("5")))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            val assignment = repository.getDefault(ModelType.DEFAULT)
            assertEquals(ApiModelConfigurationId("5"), assignment?.apiConfigId)
        }

    @Test
    fun `provided assignment to legacy FAST slot is rejected`() =
        runTest {
            @Suppress("DEPRECATION")
            val outcome =
                useCase(ModelType.FAST, target = DefaultModelTarget.Provided("openai/gpt-5"))

            assertTrue(outcome is SetDefaultModelOutcome.InvalidAssignment)
            @Suppress("DEPRECATION")
            assertNull(repository.getDefault(ModelType.FAST))
        }

    @Test
    fun `api and local assignments to legacy THINKING slot are rejected`() =
        runTest {
            @Suppress("DEPRECATION")
            val apiOutcome =
                useCase(ModelType.THINKING, target = DefaultModelTarget.Api(ApiModelConfigurationId("5")))
            @Suppress("DEPRECATION")
            val localOutcome =
                useCase(ModelType.THINKING, target = DefaultModelTarget.Local(LocalModelConfigurationId("1")))

            assertTrue(apiOutcome is SetDefaultModelOutcome.InvalidAssignment)
            assertTrue(localOutcome is SetDefaultModelOutcome.InvalidAssignment)
            @Suppress("DEPRECATION")
            assertNull(repository.getDefault(ModelType.THINKING))
        }

    @Test
    fun `tts assignment to legacy FAST slot is rejected`() =
        runTest {
            @Suppress("DEPRECATION")
            val outcome =
                useCase(ModelType.FAST, target = DefaultModelTarget.Tts(TtsProviderId("tts-1")))

            assertEquals(
                SetDefaultModelOutcome.InvalidAssignment(DEPRECATED_SLOT_MESSAGE),
                outcome,
            )
            @Suppress("DEPRECATION")
            assertNull(repository.getDefault(ModelType.FAST))
        }

    @Test
    fun `media assignment to legacy THINKING slot is rejected`() =
        runTest {
            @Suppress("DEPRECATION")
            val outcome =
                useCase(ModelType.THINKING, target = DefaultModelTarget.Media(MediaProviderId("media-1")))

            assertEquals(
                SetDefaultModelOutcome.InvalidAssignment(DEPRECATED_SLOT_MESSAGE),
                outcome,
            )
            @Suppress("DEPRECATION")
            assertNull(repository.getDefault(ModelType.THINKING))
        }

    @Test
    fun `live voice assignment to legacy FAST slot is rejected`() =
        runTest {
            @Suppress("DEPRECATION")
            val outcome =
                useCase(ModelType.FAST, target = DefaultModelTarget.LiveVoice(LiveVoiceProviderId("lv-1")))

            assertEquals(
                SetDefaultModelOutcome.InvalidAssignment(DEPRECATED_SLOT_MESSAGE),
                outcome,
            )
            @Suppress("DEPRECATION")
            assertNull(repository.getDefault(ModelType.FAST))
        }

    @Test
    fun `set DEFAULT slot back to ON_DEVICE`() =
        runTest {
            val outcome =
                useCase(ModelType.DEFAULT, target = DefaultModelTarget.Local(LocalModelConfigurationId("1")))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            val assignment = repository.getDefault(ModelType.DEFAULT)
            assertEquals(LocalModelConfigurationId("1"), assignment?.localConfigId)
        }

    @Test
    fun `set MAIN chat slot to Provided catalog model`() =
        runTest {
            val outcome =
                useCase(ModelType.MAIN, target = DefaultModelTarget.Provided("openai/gpt-5"))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            val assignment = repository.getDefault(ModelType.MAIN)
            assertEquals(ModelSource.PROVIDED, assignment?.source)
            assertEquals("openai/gpt-5", assignment?.providedModelId)
            assertEquals("openai/gpt-5", assignment?.effectiveModelId)
            assertNull(assignment?.apiConfigId)
            assertNull(assignment?.localConfigId)
        }

    @Test
    fun `Provided assignment is rejected for non-chat slots without reading allowlist`() =
        runTest {
            enabledModelsPort.failure = java.io.IOException("allowlist should not be read")

            val outcome =
                useCase(ModelType.TTS, target = DefaultModelTarget.Provided("openai/gpt-5"))

            assertTrue(outcome is SetDefaultModelOutcome.InvalidAssignment)
            assertNull(repository.getDefault(ModelType.TTS))
        }

    @Test
    fun `Provided assignment is rejected for unknown catalog ids`() =
        runTest {
            val outcome =
                useCase(ModelType.DEFAULT, target = DefaultModelTarget.Provided("nope/unknown"))

            assertTrue(outcome is SetDefaultModelOutcome.InvalidAssignment)
            assertNull(repository.getDefault(ModelType.DEFAULT))
        }

    @Test
    fun `Provided assignment succeeds when seeded and enabled`() =
        runTest {
            enabledModelsPort.seedIfUnseeded(setOf("openai/gpt-5"))

            val enabledOutcome =
                useCase(ModelType.DEFAULT, target = DefaultModelTarget.Provided("openai/gpt-5"))

            assertEquals(SetDefaultModelOutcome.Success, enabledOutcome)
            assertEquals("openai/gpt-5", repository.getDefault(ModelType.DEFAULT)?.providedModelId)
        }

    @Test
    fun `Provided assignment is rejected when seeded and disabled`() =
        runTest {
            enabledModelsPort.seedIfUnseeded(setOf("openai/gpt-5"))

            val disabledOutcome =
                useCase(ModelType.DEFAULT, target = DefaultModelTarget.Provided("anthropic/claude-sonnet-4.5"))

            assertTrue(disabledOutcome is SetDefaultModelOutcome.InvalidAssignment)
            assertNull(repository.getDefault(ModelType.DEFAULT))
        }

    private fun liveCatalogUseCase(): SetDefaultModelUseCase =
        SetDefaultModelTestFixture(enabledModelsGuard = enabledModelsGuard).apply {
            defaultModelRepository = repository
            liveCatalogPort =
                FakeLiveProvidedCatalogPort(
                    initialCatalog =
                        listOf(
                            ProvidedRosterModel(
                                modelId = "acme/new-model",
                                displayName = "Acme: New Model",
                                isMultimodal = false,
                                contextLength = 128000,
                                promptUsdPerMillion = 0.5,
                                completionUsdPerMillion = 2.0,
                                supportsReasoning = false,
                            ),
                        ),
                )
        }.build()

    @Test
    fun `Provided assignment accepts a live-only model the user enabled`() =
        runTest {
            enabledModelsPort.seedIfUnseeded(setOf("acme/new-model"))

            val outcome =
                liveCatalogUseCase()(ModelType.DEFAULT, target = DefaultModelTarget.Provided("acme/new-model"))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            assertEquals("acme/new-model", repository.getDefault(ModelType.DEFAULT)?.providedModelId)
        }

    @Test
    fun `Provided assignment rejects a live-only non-default model while unseeded`() =
        runTest {
            val outcome =
                liveCatalogUseCase()(ModelType.DEFAULT, target = DefaultModelTarget.Provided("acme/new-model"))

            assertTrue(outcome is SetDefaultModelOutcome.InvalidAssignment)
            assertNull(repository.getDefault(ModelType.DEFAULT))
        }

    @Test
    fun `Provided assignment accepts a default-enabled live model while unseeded`() =
        runTest {
            val useCase =
                SetDefaultModelTestFixture(enabledModelsGuard = enabledModelsGuard).apply {
                    defaultModelRepository = repository
                    liveCatalogPort =
                        FakeLiveProvidedCatalogPort(
                            initialCatalog =
                                listOf(
                                    ProvidedRosterModel(
                                        modelId = "openai/gpt-5",
                                        displayName = "OpenAI: GPT-5",
                                        isMultimodal = true,
                                        contextLength = 400000,
                                        promptUsdPerMillion = 1.25,
                                        completionUsdPerMillion = 10.0,
                                        supportsReasoning = false,
                                    ),
                                ),
                        )
                }.build()

            val outcome = useCase(ModelType.DEFAULT, target = DefaultModelTarget.Provided("openai/gpt-5"))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            assertEquals("openai/gpt-5", repository.getDefault(ModelType.DEFAULT)?.providedModelId)
        }

    @Test
    fun `Provided assignment rejects a live-only model outside the seeded allowlist`() =
        runTest {
            enabledModelsPort.seedIfUnseeded(setOf("openai/gpt-5"))

            val outcome =
                liveCatalogUseCase()(ModelType.DEFAULT, target = DefaultModelTarget.Provided("acme/new-model"))

            assertTrue(outcome is SetDefaultModelOutcome.InvalidAssignment)
            assertNull(repository.getDefault(ModelType.DEFAULT))
        }

    @Test
    fun `Provided assignment rejects an RC non-default model with empty live catalog while unseeded`() =
        runTest {
            val modelId = "acme/rc-only-model"
            val useCase =
                SetDefaultModelTestFixture(enabledModelsGuard = enabledModelsGuard).apply {
                    defaultModelRepository = repository
                    providedCatalogPort =
                        FakeProvidedCatalogPort(
                            initialRoster =
                                listOf(
                                    ProvidedRosterModel(
                                        modelId = modelId,
                                        displayName = "Acme: RC Only",
                                        isMultimodal = false,
                                        contextLength = 128000,
                                        promptUsdPerMillion = 0.5,
                                        completionUsdPerMillion = 2.0,
                                        supportsReasoning = false,
                                    ),
                                ),
                            initialDefaultEnabledModelIds = emptySet(),
                        )
                    liveCatalogPort =
                        FakeLiveProvidedCatalogPort(
                            initialCatalog = providedCatalogPort.snapshot.value.roster,
                        )
                }.build()

            val unseededOutcome = useCase(ModelType.DEFAULT, target = DefaultModelTarget.Provided(modelId))
            assertTrue(unseededOutcome is SetDefaultModelOutcome.InvalidAssignment)
            assertNull(repository.getDefault(ModelType.DEFAULT))

            enabledModelsPort.seedIfUnseeded(setOf(modelId))

            val seededOutcome = useCase(ModelType.DEFAULT, target = DefaultModelTarget.Provided(modelId))
            assertEquals(SetDefaultModelOutcome.Success, seededOutcome)
            assertEquals(modelId, repository.getDefault(ModelType.DEFAULT)?.providedModelId)
        }

    @Test
    fun `set TTS slot to TTS provider`() =
        runTest {
            val ttsId = TtsProviderId("tts-1")
            val outcome =
                useCase(ModelType.TTS, target = DefaultModelTarget.Tts(ttsId))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            val assignment = repository.getDefault(ModelType.TTS)
            assertEquals(ttsId, assignment?.ttsProviderId)
        }

    @Test
    @DisplayName("LV-SETDEFAULT-001")
    fun lvSetDefault001_liveVoiceSlotAcceptsOnlyLiveVoiceProviderId() =
        runTest {
            val liveVoiceId = LiveVoiceProviderId("lv-1")
            val successOutcome =
                useCase(ModelType.LIVE_VOICE, target = DefaultModelTarget.LiveVoice(liveVoiceId))

            assertEquals(SetDefaultModelOutcome.Success, successOutcome)
            val assignment = repository.getDefault(ModelType.LIVE_VOICE)
            assertEquals(liveVoiceId, assignment?.liveVoiceProviderId)
            assertNull(assignment?.localConfigId)
            assertNull(assignment?.apiConfigId)
            assertNull(assignment?.ttsProviderId)
            assertNull(assignment?.mediaProviderId)

            val outcome =
                useCase(ModelType.LIVE_VOICE, target = DefaultModelTarget.Api(ApiModelConfigurationId("api-1")))
            assertEquals(
                SetDefaultModelOutcome.InvalidAssignment("Live Voice slot is LIVE_VOICE-only."),
                outcome,
            )
        }

    @Test
    @DisplayName("LV-SETDEFAULT-002")
    fun lvSetDefault002_liveVoiceSlotRejectsWrongProviderTarget() =
        runTest {
            val outcome =
                useCase(ModelType.LIVE_VOICE, target = DefaultModelTarget.Tts(TtsProviderId("tts-1")))

            assertEquals(
                SetDefaultModelOutcome.InvalidAssignment("Live Voice slot is LIVE_VOICE-only."),
                outcome,
            )
        }

    @Test
    @DisplayName("MPK-010 Local IMAGE_GENERATION assign allowed when pack complete")
    fun mpk010_localImageGenerationAssignAllowedWhenPackComplete() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.SD15_CONFIG_ID)
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SD15_QNN_SHA256),
            )
            modelPackVerifier.completenessByPackId[ModelPackTestFixtures.PACK_ID] =
                ModelPackCompleteness(
                    packId = ModelPackTestFixtures.PACK_ID,
                    installedCount = 1,
                    totalCount = 1,
                    isComplete = true,
                    members = emptyList(),
                )

            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            assertEquals(configId, repository.getDefault(ModelType.IMAGE_GENERATION)?.localConfigId)
        }

    @Test
    @DisplayName("MPK-016 Partial assign blocked with exact message")
    fun mpk016_partialAssignBlockedWithExactMessage() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.SD15_CONFIG_ID)
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SD15_QNN_SHA256),
            )
            modelPackVerifier.completenessByPackId[ModelPackTestFixtures.PACK_ID] =
                ModelPackCompleteness(
                    packId = ModelPackTestFixtures.PACK_ID,
                    installedCount = 0,
                    totalCount = 1,
                    isComplete = false,
                    members = emptyList(),
                )

            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))

            assertEquals(
                SetDefaultModelOutcome.PackNotComplete(ModelPackTestFixtures.PACK_INCOMPLETE_MESSAGE),
                outcome,
            )
            assertNull(repository.getDefault(ModelType.IMAGE_GENERATION)?.localConfigId)
        }

    @Test
    @DisplayName("MPK-018 Assign does not auto-queue downloads")
    fun mpk018_assignDoesNotAutoQueueDownloads() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.SD15_CONFIG_ID)
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SD15_QNN_SHA256),
            )
            modelPackVerifier.completenessByPackId[ModelPackTestFixtures.PACK_ID] =
                ModelPackCompleteness(
                    packId = ModelPackTestFixtures.PACK_ID,
                    installedCount = 0,
                    totalCount = 1,
                    isComplete = false,
                    members = emptyList(),
                )

            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))

            assertTrue(outcome is SetDefaultModelOutcome.PackNotComplete)
        }

    @Test
    fun `IMAGE_GENERATION local assign blocked when on-device feature disabled`() =
        runTest {
            gpuCapabilityPort.localImageGenerationSupported = false
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.SD15_CONFIG_ID)
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SD15_QNN_SHA256),
            )

            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))

            assertEquals(
                SetDefaultModelOutcome.UnsupportedLocalModel(LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE),
                outcome,
            )
            assertNull(repository.getDefault(ModelType.IMAGE_GENERATION)?.localConfigId)
        }

    @Test
    fun `IMAGE_GENERATION slot rejects ordinary local chat model`() =
        runTest {
            val configId = LocalModelConfigurationId("chat-config")
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, "ordinary-chat-model-sha"),
            )

            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))

            assertEquals(
                SetDefaultModelOutcome.UnsupportedLocalModel(
                    "Image generation slot requires a supported local diffusion model.",
                ),
                outcome,
            )
        }

    @Test
    fun `SCN-USECASE-VISION-001 Vision Default Requires Multimodal Preset`() =
        runTest {
            val configId = ApiModelConfigurationId("config-1")
            val credId = ApiCredentialsId("cred-1")
            apiModelRepository.seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = configId,
                        apiCredentialsId = credId,
                        modelId = "gpt-4o",
                        isMultimodal = false,
                        displayName = "Text Only",
                    ),
                ),
            )
            apiModelRepository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = credId,
                        displayName = "OpenAI",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = "openai",
                    ),
                ),
            )

            val outcome = useCase(ModelType.VISION, target = DefaultModelTarget.Api(configId))

            assertTrue(outcome is SetDefaultModelOutcome.UnsupportedProvider)
            assertTrue(
                (outcome as SetDefaultModelOutcome.UnsupportedProvider).message.contains(
                    "multimodal",
                    ignoreCase = true,
                ),
            )
        }

    @Test
    fun `set VISION slot rejects local model assignments`() =
        runTest {
            val outcome =
                useCase(ModelType.VISION, target = DefaultModelTarget.Local(LocalModelConfigurationId("vision-local")))

            assertEquals(SetDefaultModelOutcome.InvalidAssignment("Vision slot is API-only."), outcome)
        }

    @Test
    fun `SCN-USECASE-CHAT-001 MAIN slot rejects provider that does not support chat`() =
        runTest {
            val configId = ApiModelConfigurationId("config-fal")
            val credId = ApiCredentialsId("cred-fal")
            apiModelRepository.seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = configId,
                        apiCredentialsId = credId,
                        modelId = "fal-ai/flux",
                        displayName = "FAL Flux",
                    ),
                ),
            )
            apiModelRepository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = credId,
                        displayName = "FAL",
                        provider = ApiProvider.FAL,
                        credentialAlias = "fal-alias",
                    ),
                ),
            )

            val outcome = useCase(ModelType.MAIN, target = DefaultModelTarget.Api(configId))

            assertTrue(outcome is SetDefaultModelOutcome.UnsupportedProvider)
            assertTrue(
                (outcome as SetDefaultModelOutcome.UnsupportedProvider).message.contains(
                    "does not support chat",
                    ignoreCase = true,
                ),
            )
        }

    @Test
    fun `SCN-USECASE-CHAT-002 DEFAULT slot rejects provider that does not support chat`() =
        runTest {
            val configId = ApiModelConfigurationId("config-fal-2")
            val credId = ApiCredentialsId("cred-fal-2")
            apiModelRepository.seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = configId,
                        apiCredentialsId = credId,
                        modelId = "fal-ai/flux",
                        displayName = "FAL Flux",
                    ),
                ),
            )
            apiModelRepository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = credId,
                        displayName = "FAL",
                        provider = ApiProvider.FAL,
                        credentialAlias = "fal-alias-2",
                    ),
                ),
            )

            val outcome = useCase(ModelType.DEFAULT, target = DefaultModelTarget.Api(configId))

            assertTrue(outcome is SetDefaultModelOutcome.UnsupportedProvider)
            assertTrue(
                (outcome as SetDefaultModelOutcome.UnsupportedProvider).message.contains(
                    "does not support chat",
                    ignoreCase = true,
                ),
            )
        }

    @Test
    fun `MAIN slot accepts provider that supports chat`() =
        runTest {
            val configId = ApiModelConfigurationId("config-anthropic")
            val credId = ApiCredentialsId("cred-anthropic")
            apiModelRepository.seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = configId,
                        apiCredentialsId = credId,
                        modelId = "claude-opus-4-8",
                        displayName = "Claude",
                    ),
                ),
            )
            apiModelRepository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = credId,
                        displayName = "Anthropic",
                        provider = ApiProvider.ANTHROPIC,
                        credentialAlias = "anthropic-alias",
                    ),
                ),
            )

            val outcome = useCase(ModelType.MAIN, target = DefaultModelTarget.Api(configId))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            val assignment = repository.getDefault(ModelType.MAIN)
            assertEquals(configId, assignment?.apiConfigId)
        }

    @Test
    fun `VISION slot rejects provider that does not support chat`() =
        runTest {
            val configId = ApiModelConfigurationId("config-fal-vision")
            val credId = ApiCredentialsId("cred-fal-vision")
            apiModelRepository.seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = configId,
                        apiCredentialsId = credId,
                        modelId = "fal-ai/flux-pro",
                        isMultimodal = true,
                        displayName = "FAL Flux",
                    ),
                ),
            )
            apiModelRepository.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = credId,
                        displayName = "FAL",
                        provider = ApiProvider.FAL,
                        credentialAlias = "fal-vision",
                    ),
                ),
            )

            val outcome = useCase(ModelType.VISION, target = DefaultModelTarget.Api(configId))

            assertTrue(outcome is SetDefaultModelOutcome.UnsupportedProvider)
            assertTrue(
                (outcome as SetDefaultModelOutcome.UnsupportedProvider).message.contains(
                    "does not support vision",
                    ignoreCase = true,
                ),
            )
        }

    private fun localAsset(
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

    @Test
    fun `SET-003 direct Gen2 SDXL assignment throws exact IllegalArgumentException`() =
        runTest {
            val configId = LocalModelConfigurationId("sdxl-local-config")
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SDXL_QNN_SHA256),
            )

            capabilityPort.capabilities =
                LocalImageGenerationCapabilities(
                    npuAvailable = LocalImageGenTriState.YES,
                    sd15NpuSupported = LocalImageGenTriState.YES,
                    sd15CpuSupported = LocalImageGenTriState.NO,
                    sdxlNpuSupported = LocalImageGenTriState.NO,
                    recommendedBackend = LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = LocalImageGenerationModelId.SD15_QNN,
                    diagnostics = emptyList(),
                    disabledReasonsByModelId =
                        mapOf(
                            LocalImageGenerationModelId.SDXL_QNN to "Requires Snapdragon 8 Gen 3+ with QNN.",
                        ),
                )

            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))

            assertEquals(
                SetDefaultModelOutcome.UnsupportedLocalModel("Requires Snapdragon 8 Gen 3+ with QNN."),
                outcome,
            )
        }

    @Test
    fun `SET-004 direct Gen3 SDXL assignment succeeds when pack complete`() =
        runTest {
            val configId = LocalModelConfigurationId("sdxl-local-config")
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SDXL_QNN_SHA256),
            )

            capabilityPort.capabilities =
                LocalImageGenerationCapabilities(
                    npuAvailable = LocalImageGenTriState.YES,
                    sd15NpuSupported = LocalImageGenTriState.YES,
                    sd15CpuSupported = LocalImageGenTriState.NO,
                    sdxlNpuSupported = LocalImageGenTriState.YES,
                    recommendedBackend = LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = LocalImageGenerationModelId.SDXL_QNN,
                    diagnostics = emptyList(),
                )

            modelPackVerifier.completenessByPackId["sdxl-t2i"] =
                ModelPackCompleteness(
                    packId = "sdxl-t2i",
                    installedCount = 1,
                    totalCount = 1,
                    isComplete = true,
                    members = emptyList(),
                )

            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            assertEquals(configId, repository.getDefault(ModelType.IMAGE_GENERATION)?.localConfigId)
            assertTrue(capabilityPort.getCapabilitiesCallCount >= 1)
        }

    @Test
    fun `SET-005 incomplete SDXL assignment throws existing pack incomplete message`() =
        runTest {
            val configId = LocalModelConfigurationId("sdxl-local-config")
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SDXL_QNN_SHA256),
            )

            capabilityPort.capabilities =
                LocalImageGenerationCapabilities(
                    npuAvailable = LocalImageGenTriState.YES,
                    sd15NpuSupported = LocalImageGenTriState.YES,
                    sd15CpuSupported = LocalImageGenTriState.NO,
                    sdxlNpuSupported = LocalImageGenTriState.YES,
                    recommendedBackend = LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = LocalImageGenerationModelId.SDXL_QNN,
                    diagnostics = emptyList(),
                )

            modelPackVerifier.completenessByPackId["sdxl-t2i"] =
                ModelPackCompleteness(
                    packId = "sdxl-t2i",
                    installedCount = 0,
                    totalCount = 1,
                    isComplete = false,
                    members = emptyList(),
                )

            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))

            assertEquals(
                SetDefaultModelOutcome.PackNotComplete(
                    "Local image pack is not fully downloaded. Download all pack files from Local AI Models before assigning.",
                ),
                outcome,
            )
        }

    @Test
    fun `SET-006 local image edit assignment succeeds when vae_encoder is present`() =
        runTest {
            val configId = LocalModelConfigurationId("sdxl-local-config")
            val modelDir =
                kotlin.io.path
                    .createTempDirectory()
                    .toFile()
            java.io.File(modelDir, "vae_encoder.bin").writeText("encoder")
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SDXL_QNN_SHA256),
            )
            capabilityPort.capabilities =
                LocalImageGenerationCapabilities(
                    npuAvailable = LocalImageGenTriState.YES,
                    sd15NpuSupported = LocalImageGenTriState.YES,
                    sd15CpuSupported = LocalImageGenTriState.NO,
                    sdxlNpuSupported = LocalImageGenTriState.YES,
                    recommendedBackend = LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = LocalImageGenerationModelId.SDXL_QNN,
                    diagnostics = emptyList(),
                )
            modelPackVerifier.completenessByPackId["sdxl-t2i"] =
                ModelPackCompleteness(
                    packId = "sdxl-t2i",
                    installedCount = 1,
                    totalCount = 1,
                    isComplete = true,
                    members = emptyList(),
                )
            localStableDiffusionTargetResolver.launchDir = DownloadedModelPath(modelDir.absolutePath)

            val outcome = useCase(ModelType.IMAGE_EDIT, target = DefaultModelTarget.Local(configId))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            assertEquals(configId, repository.getDefault(ModelType.IMAGE_EDIT)?.localConfigId)
        }

    @Test
    fun `SET-007 local image edit assignment fails when vae_encoder is missing`() =
        runTest {
            val configId = LocalModelConfigurationId("sdxl-local-config")
            val modelDir =
                kotlin.io.path
                    .createTempDirectory()
                    .toFile()
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SDXL_QNN_SHA256),
            )
            capabilityPort.capabilities =
                LocalImageGenerationCapabilities(
                    npuAvailable = LocalImageGenTriState.YES,
                    sd15NpuSupported = LocalImageGenTriState.YES,
                    sd15CpuSupported = LocalImageGenTriState.NO,
                    sdxlNpuSupported = LocalImageGenTriState.YES,
                    recommendedBackend = LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = LocalImageGenerationModelId.SDXL_QNN,
                    diagnostics = emptyList(),
                )
            modelPackVerifier.completenessByPackId["sdxl-t2i"] =
                ModelPackCompleteness(
                    packId = "sdxl-t2i",
                    installedCount = 1,
                    totalCount = 1,
                    isComplete = true,
                    members = emptyList(),
                )
            localStableDiffusionTargetResolver.launchDir = DownloadedModelPath(modelDir.absolutePath)

            val outcome = useCase(ModelType.IMAGE_EDIT, target = DefaultModelTarget.Local(configId))

            assertEquals(
                SetDefaultModelOutcome.UnsupportedLocalModel(
                    SetDefaultModelUseCaseImpl.IMG2IMG_ENCODER_MISSING_MESSAGE,
                ),
                outcome,
            )
        }

    @Test
    fun `SET-008 direct Gen2 Juggernaut assignment throws exact IllegalArgumentException`() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.JUGGERNAUT_CONFIG_ID)
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, ModelPackTestFixtures.JUGGERNAUT_DIFFUSION_SHA),
            )

            capabilityPort.capabilities =
                LocalImageGenerationCapabilities(
                    npuAvailable = LocalImageGenTriState.YES,
                    sd15NpuSupported = LocalImageGenTriState.YES,
                    sd15CpuSupported = LocalImageGenTriState.NO,
                    sdxlNpuSupported = LocalImageGenTriState.NO,
                    juggernautXlNpuSupported = LocalImageGenTriState.NO,
                    recommendedBackend = LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = LocalImageGenerationModelId.SD15_QNN,
                    diagnostics = emptyList(),
                    disabledReasonsByModelId =
                        mapOf(
                            LocalImageGenerationModelId.JUGGERNAUT_XL_QNN to
                                "Requires Snapdragon 8 Gen 3+ with QNN.",
                        ),
                )

            val outcome = useCase(ModelType.IMAGE_EDIT, target = DefaultModelTarget.Local(configId))

            assertEquals(
                SetDefaultModelOutcome.UnsupportedLocalModel("Requires Snapdragon 8 Gen 3+ with QNN."),
                outcome,
            )
        }

    @Test
    fun `SET-009 direct Gen3 Juggernaut IMAGE_EDIT assignment succeeds when pack complete`() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.JUGGERNAUT_CONFIG_ID)
            val modelDir =
                kotlin.io.path
                    .createTempDirectory()
                    .toFile()
            java.io.File(modelDir, "vae_encoder.bin").writeText("encoder")
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, ModelPackTestFixtures.JUGGERNAUT_DIFFUSION_SHA),
            )

            capabilityPort.capabilities =
                LocalImageGenerationCapabilities(
                    npuAvailable = LocalImageGenTriState.YES,
                    sd15NpuSupported = LocalImageGenTriState.YES,
                    sd15CpuSupported = LocalImageGenTriState.NO,
                    sdxlNpuSupported = LocalImageGenTriState.YES,
                    juggernautXlNpuSupported = LocalImageGenTriState.YES,
                    recommendedBackend = LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = LocalImageGenerationModelId.SD15_QNN,
                    diagnostics = emptyList(),
                )

            modelPackVerifier.completenessByPackId[ModelPackTestFixtures.JUGGERNAUT_PACK_ID] =
                ModelPackCompleteness(
                    packId = ModelPackTestFixtures.JUGGERNAUT_PACK_ID,
                    installedCount = 2,
                    totalCount = 2,
                    isComplete = true,
                    members = emptyList(),
                )
            localStableDiffusionTargetResolver.launchDir = DownloadedModelPath(modelDir.absolutePath)

            val outcome = useCase(ModelType.IMAGE_EDIT, target = DefaultModelTarget.Local(configId))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            assertEquals(configId, repository.getDefault(ModelType.IMAGE_EDIT)?.localConfigId)
        }

    @Test
    fun `SET-010 Juggernaut IMAGE_EDIT assignment without vae_encoder throws encoder message`() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.JUGGERNAUT_CONFIG_ID)
            val modelDir =
                kotlin.io.path
                    .createTempDirectory()
                    .toFile()
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, ModelPackTestFixtures.JUGGERNAUT_DIFFUSION_SHA),
            )

            capabilityPort.capabilities =
                LocalImageGenerationCapabilities(
                    npuAvailable = LocalImageGenTriState.YES,
                    sd15NpuSupported = LocalImageGenTriState.YES,
                    sd15CpuSupported = LocalImageGenTriState.NO,
                    sdxlNpuSupported = LocalImageGenTriState.YES,
                    juggernautXlNpuSupported = LocalImageGenTriState.YES,
                    recommendedBackend = LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = LocalImageGenerationModelId.SD15_QNN,
                    diagnostics = emptyList(),
                )

            modelPackVerifier.completenessByPackId[ModelPackTestFixtures.JUGGERNAUT_PACK_ID] =
                ModelPackCompleteness(
                    packId = ModelPackTestFixtures.JUGGERNAUT_PACK_ID,
                    installedCount = 2,
                    totalCount = 2,
                    isComplete = true,
                    members = emptyList(),
                )
            localStableDiffusionTargetResolver.launchDir = DownloadedModelPath(modelDir.absolutePath)

            val outcome = useCase(ModelType.IMAGE_EDIT, target = DefaultModelTarget.Local(configId))

            assertEquals(
                SetDefaultModelOutcome.UnsupportedLocalModel(
                    SetDefaultModelUseCaseImpl.IMG2IMG_ENCODER_MISSING_MESSAGE,
                ),
                outcome,
            )
        }

    @Test
    fun `chat slot rejects missing API configuration`() =
        runTest {
            val outcome =
                useCase(ModelType.MAIN, target = DefaultModelTarget.Api(ApiModelConfigurationId("missing")))

            assertEquals(
                SetDefaultModelOutcome.MissingApiConfiguration(
                    "Chat slot requires a valid API model configuration.",
                ),
                outcome,
            )
        }

    @Test
    fun `chat slot rejects missing API credentials`() =
        runTest {
            val configId = ApiModelConfigurationId("config-no-creds")
            apiModelRepository.seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = configId,
                        apiCredentialsId = ApiCredentialsId("no-creds"),
                        modelId = "gpt-4o",
                        displayName = "NoCreds",
                    ),
                ),
            )

            val outcome = useCase(ModelType.MAIN, target = DefaultModelTarget.Api(configId))

            assertEquals(
                SetDefaultModelOutcome.MissingApiCredentials("Chat slot requires valid API credentials."),
                outcome,
            )
        }

    @Test
    fun `vision slot rejects missing API assignment`() =
        runTest {
            val outcome = useCase(ModelType.VISION, target = DefaultModelTarget.Tts(TtsProviderId("tts-1")))

            assertEquals(
                SetDefaultModelOutcome.InvalidAssignment("Vision slot requires an API model assignment."),
                outcome,
            )
        }

    @Test
    fun `vision slot rejects missing API credentials`() =
        runTest {
            val configId = ApiModelConfigurationId("vision-no-creds")
            apiModelRepository.seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = configId,
                        apiCredentialsId = ApiCredentialsId("vision-no-creds"),
                        modelId = "gpt-4o",
                        isMultimodal = true,
                        displayName = "NoCreds",
                    ),
                ),
            )

            val outcome = useCase(ModelType.VISION, target = DefaultModelTarget.Api(configId))

            assertEquals(
                SetDefaultModelOutcome.MissingApiCredentials("Vision slot requires valid API credentials."),
                outcome,
            )
        }

    @Test
    fun `TTS slot rejects non-TTS assignment`() =
        runTest {
            val outcome =
                useCase(
                    ModelType.TTS,
                    target = DefaultModelTarget.Local(LocalModelConfigurationId("local-1")),
                )

            assertEquals(
                SetDefaultModelOutcome.InvalidAssignment("TTS slot is TTS-only."),
                outcome,
            )
        }

    @Test
    fun `TTS slot rejects API assignment`() =
        runTest {
            val outcome =
                useCase(ModelType.TTS, target = DefaultModelTarget.Api(ApiModelConfigurationId("api-1")))

            assertEquals(SetDefaultModelOutcome.InvalidAssignment("TTS slot is TTS-only."), outcome)
        }

    @Test
    fun `media slot rejects non-media assignment`() =
        runTest {
            val outcome = useCase(ModelType.VIDEO_GENERATION, target = DefaultModelTarget.Tts(TtsProviderId("tts-1")))

            assertEquals(
                SetDefaultModelOutcome.InvalidAssignment("Media generation slots are Media-only."),
                outcome,
            )
        }

    @Test
    fun `media slot rejects local assignment`() =
        runTest {
            val outcome =
                useCase(ModelType.MUSIC_GENERATION, target = DefaultModelTarget.Local(LocalModelConfigurationId("local-1")))

            assertEquals(
                SetDefaultModelOutcome.InvalidAssignment("Media generation slots are Media-only."),
                outcome,
            )
        }

    @Test
    fun `image slot rejects API assignment in place of local or media`() =
        runTest {
            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Tts(TtsProviderId("tts-1")))

            assertEquals(
                SetDefaultModelOutcome.InvalidAssignment(
                    "Image generation slot accepts a local model or a media provider.",
                ),
                outcome,
            )
        }

    @Test
    fun `image slot rejects API assignment`() =
        runTest {
            val outcome =
                useCase(ModelType.IMAGE_EDIT, target = DefaultModelTarget.Api(ApiModelConfigurationId("api-1")))

            assertEquals(
                SetDefaultModelOutcome.InvalidAssignment(
                    "Image edit slot accepts a local model or a media provider.",
                ),
                outcome,
            )
        }

    @Test
    fun `image slot rejects unregistered local model`() =
        runTest {
            val outcome =
                useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(LocalModelConfigurationId("unregistered")))

            assertEquals(
                SetDefaultModelOutcome.MissingLocalModel(
                    "Image generation slot requires a registered local model configuration.",
                ),
                outcome,
            )
        }

    @Test
    fun `catalog failure surfaces VerificationFailed carrying the original throwable`() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.SD15_CONFIG_ID)
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SD15_QNN_SHA256),
            )
            val catalogFailure = RuntimeException("catalog unavailable")
            modelConfigFetcher.persistedCatalogResult = Result.failure(catalogFailure)

            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))

            assertTrue(outcome is SetDefaultModelOutcome.VerificationFailed)
            assertSame(catalogFailure, (outcome as SetDefaultModelOutcome.VerificationFailed).cause)
            assertNull(repository.getDefault(ModelType.IMAGE_GENERATION)?.localConfigId)
        }

    @Test
    fun `cancelled verification surfaces CancellationException`() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.SD15_CONFIG_ID)
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SD15_QNN_SHA256),
            )
            val cancellation = CancellationException("cancelled")
            val catalog = ResolveModelCatalogUseCase(ThrowingModelConfigFetcher(cancellation))
            val cancellingUseCase = createSetDefaultUseCase(resolveModelCatalog = catalog)

            val error =
                assertFailsWith<CancellationException> {
                    cancellingUseCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))
                }

            assertSame(cancellation, error)
        }

    @Test
    fun `assigning declined complete image pack overrides decline to CHOSEN`() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.SD15_CONFIG_ID)
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SD15_QNN_SHA256),
            )
            modelPackVerifier.completenessByPackId[ModelPackTestFixtures.PACK_ID] =
                ModelPackCompleteness(
                    packId = ModelPackTestFixtures.PACK_ID,
                    installedCount = 1,
                    totalCount = 1,
                    isComplete = true,
                    members = emptyList(),
                )
            optionalPackDecisionPort.setDecision(ModelPackTestFixtures.PACK_ID, OptionalPackDecision.DECLINED)

            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            assertEquals(OptionalPackDecision.CHOSEN, optionalPackDecisionPort.getDecision(ModelPackTestFixtures.PACK_ID))
        }

    @Test
    fun `attempting to assign declined incomplete image pack clears remembered decline while rejecting`() =
        runTest {
            val configId = LocalModelConfigurationId(ModelPackTestFixtures.SD15_CONFIG_ID)
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, LocalImageGenerationModelRegistry.SD15_QNN_SHA256),
            )
            modelPackVerifier.completenessByPackId[ModelPackTestFixtures.PACK_ID] =
                ModelPackCompleteness(
                    packId = ModelPackTestFixtures.PACK_ID,
                    installedCount = 0,
                    totalCount = 1,
                    isComplete = false,
                    members = emptyList(),
                )
            optionalPackDecisionPort.setDecision(ModelPackTestFixtures.PACK_ID, OptionalPackDecision.DECLINED)

            val outcome = useCase(ModelType.IMAGE_GENERATION, target = DefaultModelTarget.Local(configId))

            assertTrue(outcome is SetDefaultModelOutcome.PackNotComplete)
            assertEquals(OptionalPackDecision.NOT_CHOSEN, optionalPackDecisionPort.getDecision(ModelPackTestFixtures.PACK_ID))
        }

    @Test
    fun `assigning declined standalone optional chat model overrides decline to CHOSEN`() =
        runTest {
            val configId = LocalModelConfigurationId("chat-config-1")
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, "chat-sha-1"),
            )
            optionalPackDecisionPort.setDecision("asset:model.gguf", OptionalPackDecision.DECLINED)

            val outcome = useCase(ModelType.MAIN, target = DefaultModelTarget.Local(configId))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
            assertEquals(OptionalPackDecision.CHOSEN, optionalPackDecisionPort.getDecision("asset:model.gguf"))
        }

    @Test
    fun `decision persistence IOException does not fail setDefault`() =
        runTest {
            val configId = LocalModelConfigurationId("chat-config-2")
            localModelRepository.seedAssetForConfig(
                configId,
                localAsset(configId, "chat-sha-2"),
            )
            val failingDecisionPort =
                object : com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort by FakeOptionalPackDecisionPort() {
                    override suspend fun setDecision(
                        packId: String,
                        decision: OptionalPackDecision,
                    ) {
                        throw java.io.IOException("disk full")
                    }
                }
            val resolveModelCatalog = ResolveModelCatalogUseCase(modelConfigFetcher)
            val resilientUseCase =
                createSetDefaultUseCase(
                    resolveModelCatalog = resolveModelCatalog,
                    decisionPort = failingDecisionPort,
                )

            val outcome = resilientUseCase(ModelType.MAIN, target = DefaultModelTarget.Local(configId))

            assertEquals(SetDefaultModelOutcome.Success, outcome)
        }

    /** Fetcher whose persisted-catalog lookup throws [failure] (cancellation tests). */
    private class ThrowingModelConfigFetcher(
        private val failure: Throwable,
    ) : ModelConfigFetcherPort {
        override suspend fun fetchRemoteConfig(): Result<List<LocalModelAsset>> = Result.failure(failure)

        override suspend fun fetchParsedCatalog(): Result<ParsedModelCatalog> = Result.failure(failure)

        override suspend fun getPersistedParsedCatalog(): Result<ParsedModelCatalog> = throw failure

        override fun toLocalModelAssets(assets: List<RemoteModelAsset>): List<LocalModelAsset> = emptyList()
    }

    /** Returns a preset launch directory instead of resolving one from disk state. */
    private class FakeLocalStableDiffusionTargetResolver :
        LocalStableDiffusionTargetResolver(
            FakeLocalModelPort(),
            FakeUtilityModelFile(),
            FakeGpuCapability(),
            FakeLocalImageGenerationCapability(),
            SelectLocalImageGenerationBackendUseCase(),
            FakeQnnModelDirectoryPort(),
        ) {
        var launchDir: DownloadedModelPath? = null

        override suspend fun resolveLaunchDir(localConfigId: LocalModelConfigurationId): DownloadedModelPath =
            launchDir ?: error("launchDir not set")
    }
}
