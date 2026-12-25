package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import app.cash.turbine.test
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class GetChatCapablePresetsUseCaseTest {
    private lateinit var localRepo: FakeLocalModelPort
    private lateinit var apiRepo: FakeApiModelPort
    private lateinit var authManager: FakeAuthManager
    private lateinit var enabledModelsPort: FakeEnabledModelsPort
    private lateinit var byokEnabledModelsPort: FakeByokEnabledModelsPort
    private lateinit var localEnabledModelsPort: FakeLocalEnabledModelsPort
    private lateinit var providedCatalogPort: FakeProvidedCatalogPort
    private lateinit var useCase: GetChatCapablePresetsUseCase

    @BeforeEach
    fun setup() {
        localRepo = FakeLocalModelPort()
        apiRepo = FakeApiModelPort()
        authManager = FakeAuthManager()
        enabledModelsPort = FakeEnabledModelsPort()
        byokEnabledModelsPort = FakeByokEnabledModelsPort()
        localEnabledModelsPort = FakeLocalEnabledModelsPort()
        providedCatalogPort =
            FakeProvidedCatalogPort(
                initialRoster =
                    listOf(
                        ProvidedRosterModel(
                            modelId = "openai/gpt-5",
                            displayName = "OpenAI: GPT-5",
                            isMultimodal = true,
                            contextLength = 0,
                            promptUsdPerMillion = 0.0,
                            completionUsdPerMillion = 0.0,
                            supportsReasoning = false,
                        ),
                        ProvidedRosterModel(
                            modelId = "anthropic/claude-sonnet-4.5",
                            displayName = "Anthropic: Claude Sonnet 4.5",
                            isMultimodal = true,
                            contextLength = 0,
                            promptUsdPerMillion = 0.0,
                            completionUsdPerMillion = 0.0,
                            supportsReasoning = false,
                        ),
                    ),
                initialDefaultEnabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
            )
        useCase =
            GetChatCapablePresetsUseCase(
                localRepo,
                apiRepo,
                authManager,
                enabledModelsPort,
                ObserveProvidedRosterUseCase(
                    providedCatalogPort,
                    FakeLiveProvidedCatalogPort(initialCatalog = providedCatalogPort.snapshot.value.roster),
                ),
                byokEnabledModelsPort,
                localEnabledModelsPort,
                ObserveAccountPresenceUseCase(authManager, FakeSettingsPort()),
            )
    }

    private fun signIn() {
        authManager.setAuthState(
            AuthState.Authenticated(UserProfile(uid = "uid-1", displayName = "User", email = null, photoUrl = null)),
        )
    }

    @Test
    @DisplayName("S03 — Returns chat-capable local and API assets; excludes image-gen local")
    fun s03_returnsChatCapableAssets() =
        runTest {
            signIn()
            localRepo.assets =
                listOf(
                    localAsset(
                        displayName = "Qwen 3 8B",
                        configId = "preset-A",
                    ),
                    // Real on-device pack member: pinned SHA, catalog config id, no utilityType.
                    localAsset(
                        displayName = "SD 1.5",
                        configId = "sd15-local-config",
                        sha256 = LocalImageGenerationModelRegistry.SD15_QNN_SHA256,
                    ),
                )
            apiRepo.credentials =
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("cred-1"),
                        displayName = "OpenRouter",
                        provider = ApiProvider.OPENROUTER,
                        credentialAlias = "openrouter",
                    ),
                )
            apiRepo.configurations =
                listOf(
                    ApiModelConfiguration(
                        apiCredentialsId = ApiCredentialsId("cred-1"),
                        modelId = "anthropic/claude-3.5-sonnet",
                        displayName = "Claude 3.5 Sonnet",
                    ),
                )

            val presets = useCase().first()

            assertEquals(
                listOf("Qwen 3 8B"),
                presets.localAssets.map { it.metadata.displayName },
            )
            assertTrue(presets.localAssets.none { it.metadata.displayName == "SD 1.5" })
            assertEquals(
                "OpenRouter",
                presets.apiAssets
                    .single()
                    .credentials.displayName,
            )
        }

    @Test
    @DisplayName("ENC-1036 — mixed kinds: every image pack excluded, chat models retained")
    fun enc1036_mixedKinds_excludesAllImagePacks() =
        runTest {
            localRepo.assets =
                listOf(
                    localAsset(
                        displayName = "Qwen 3 8B",
                        configId = "preset-qwen",
                    ),
                    localAsset(
                        displayName = "Gemma 4 E4B",
                        configId = "preset-gemma",
                    ),
                    localAsset(
                        displayName = "Stable Diffusion 1.5 (NPU)",
                        configId = "sd15-local-config",
                        sha256 = LocalImageGenerationModelRegistry.SD15_QNN_SHA256,
                    ),
                    localAsset(
                        displayName = "Stable Diffusion 1.5 (CPU)",
                        configId = "sd15-cpu-local-config",
                        sha256 = LocalImageGenerationModelRegistry.SD15_CPU_SHA256,
                    ),
                    localAsset(
                        displayName = "Stable Diffusion XL (NPU)",
                        configId = "sdxl-local-config",
                        sha256 = LocalImageGenerationModelRegistry.SDXL_QNN_SHA256,
                    ),
                    localAsset(
                        displayName = "Juggernaut XL (NPU)",
                        configId = "juggernaut-local-config",
                        sha256 = LocalImageGenerationModelRegistry.JUGGERNAUT_XL_QNN_SHA256,
                    ),
                    localAsset(
                        displayName = "Whisper",
                        configId = "preset-whisper",
                        utilityType = UtilityType.WHISPER,
                    ),
                )

            useCase().test {
                val presets = awaitItem()

                assertEquals(
                    listOf("Qwen 3 8B", "Gemma 4 E4B"),
                    presets.localAssets.map { it.metadata.displayName },
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("ENC-1036 — stale SHA with image catalog config id still excluded")
    fun enc1036_staleShaImageConfigId_excluded() =
        runTest {
            localRepo.assets =
                listOf(
                    localAsset(
                        displayName = "Gemma 4 E4B",
                        configId = "preset-gemma",
                    ),
                    localAsset(
                        displayName = "Juggernaut XL (NPU) drifted",
                        configId = "juggernaut-local-config",
                        sha256 = "0".repeat(64),
                    ),
                    localAsset(
                        displayName = "Stable Diffusion 1.5 (CPU) drifted",
                        configId = "sd15-cpu-local-config",
                        sha256 = "1".repeat(64),
                    ),
                )

            useCase().test {
                val presets = awaitItem()

                assertEquals(
                    listOf("Gemma 4 E4B"),
                    presets.localAssets.map { it.metadata.displayName },
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    @DisplayName("S15 — Empty catalog returns empty lists")
    fun s15_emptyCatalogReturnsEmptyLists() =
        runTest {
            localRepo.assets = emptyList()
            apiRepo.credentials = emptyList()
            apiRepo.configurations = emptyList()

            val presets = useCase().first()

            assertEquals(emptyList<LocalModelAsset>(), presets.localAssets)
            assertEquals(emptyList<ApiModelAsset>(), presets.apiAssets)
        }

    @Test
    @DisplayName("ENC-1034 — signed-in emits provided filtered by enabled allowlist")
    fun signedIn_emitsProvidedFilteredByEnabled() =
        runTest {
            signIn()
            enabledModelsPort.seed(
                EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
            )

            val presets = useCase().first()

            assertEquals(listOf("openai/gpt-5"), presets.providedAssets.map { it.modelId })
        }

    @Test
    @DisplayName("ENC-639 — seeded allowlist gates only Provided; local and BYOK assets pass through")
    fun seededAllowlist_gatesOnlyProvided() =
        runTest {
            signIn()
            enabledModelsPort.seed(
                EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
            )
            localRepo.assets =
                listOf(localAsset(displayName = "Qwen 3 8B", configId = "preset-qwen"))
            apiRepo.credentials =
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("cred-1"),
                        displayName = "OpenRouter",
                        provider = ApiProvider.OPENROUTER,
                        credentialAlias = "openrouter",
                    ),
                )
            apiRepo.configurations =
                listOf(
                    ApiModelConfiguration(
                        apiCredentialsId = ApiCredentialsId("cred-1"),
                        modelId = "anthropic/claude-3.5-sonnet",
                        displayName = "Claude 3.5 Sonnet",
                    ),
                )

            val presets = useCase().first()

            // EnabledModelsPolicy: only PROVIDED rows participate in the allowlist;
            // local and BYOK credentials live in their own tables and stay ungated.
            assertEquals(listOf("openai/gpt-5"), presets.providedAssets.map { it.modelId })
            assertEquals(listOf("Qwen 3 8B"), presets.localAssets.map { it.metadata.displayName })
            assertEquals(
                listOf("anthropic/claude-3.5-sonnet"),
                presets.apiAssets.single().configurations.map { it.modelId },
            )
        }

    @Test
    @DisplayName("ENC-1045 — seeded BYOK set filters disabled OpenRouter configs only")
    fun seededByok_filtersDisabledOpenRouterConfigs() =
        runTest {
            signIn()
            byokEnabledModelsPort.seed(
                ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-keep"), isSeeded = true),
            )
            apiRepo.credentials =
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
                )
            apiRepo.configurations =
                listOf(
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-or-keep"),
                        apiCredentialsId = ApiCredentialsId("cred-or"),
                        modelId = "openai/gpt-5",
                        displayName = "Keep",
                    ),
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-or-drop"),
                        apiCredentialsId = ApiCredentialsId("cred-or"),
                        modelId = "anthropic/claude-sonnet-4.5",
                        displayName = "Drop",
                    ),
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-oai-1"),
                        apiCredentialsId = ApiCredentialsId("cred-oai"),
                        modelId = "gpt-4o",
                        displayName = "Unaffected",
                    ),
                )

            val presets = useCase().first()

            assertEquals(
                listOf("cfg-or-keep"),
                presets.apiAssets.single { it.credentials.id == ApiCredentialsId("cred-or") }
                    .configurations.map { it.id.value },
            )
            assertEquals(
                listOf("cfg-oai-1"),
                presets.apiAssets.single { it.credentials.id == ApiCredentialsId("cred-oai") }
                    .configurations.map { it.id.value },
            )
        }

    @Test
    @DisplayName("ENC-1045 — seeded local set filters disabled local configs")
    fun seededLocal_filtersDisabledLocalConfigs() =
        runTest {
            localEnabledModelsPort.seed(
                LocalEnabledModelsState(enabledConfigIds = setOf("preset-keep"), isSeeded = true),
            )
            localRepo.assets =
                listOf(
                    localAsset(displayName = "Qwen 3 8B", configId = "preset-keep"),
                    localAsset(displayName = "Gemma 4 E4B", configId = "preset-drop"),
                )

            val presets = useCase().first()

            assertEquals(
                listOf("Qwen 3 8B"),
                presets.localAssets.map { it.metadata.displayName },
            )
        }

    @Test
    @DisplayName("ENC-1034 — signed-out emits no provided assets")
    fun signedOut_emitsNoProvided() =
        runTest {
            val presets = useCase().first()

            assertEquals(emptyList<ProvidedRosterModel>(), presets.providedAssets)
        }

    @Test
    @DisplayName("ENC-507 — no account emits local presets only")
    fun noAccount_emitsLocalOnly() =
        runTest {
            localRepo.assets =
                listOf(
                    localAsset(
                        displayName = "Qwen 3 8B",
                        configId = "preset-A",
                    ),
                )
            apiRepo.credentials =
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("cred-1"),
                        displayName = "OpenRouter",
                        provider = ApiProvider.OPENROUTER,
                        credentialAlias = "openrouter",
                    ),
                )
            apiRepo.configurations =
                listOf(
                    ApiModelConfiguration(
                        apiCredentialsId = ApiCredentialsId("cred-1"),
                        modelId = "anthropic/claude-3.5-sonnet",
                        displayName = "Claude 3.5 Sonnet",
                    ),
                )

            val presets = useCase().first()

            assertEquals(listOf("Qwen 3 8B"), presets.localAssets.map { it.metadata.displayName })
            assertEquals(emptyList<ApiModelAsset>(), presets.apiAssets)
            assertEquals(emptyList<ProvidedRosterModel>(), presets.providedAssets)
        }

    @Test
    @DisplayName("ENC-1034 — unseeded allowlist passes the full catalog when signed in")
    fun unseeded_passesCatalog() =
        runTest {
            signIn()

            val presets = useCase().first()

            assertEquals(
                listOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                presets.providedAssets.map { it.modelId },
            )
        }

    private fun liveCatalogUseCase(): GetChatCapablePresetsUseCase {
        val liveModel =
            ProvidedRosterModel(
                modelId = "acme/new-model",
                displayName = "Acme: New Model",
                isMultimodal = false,
                contextLength = 128000,
                promptUsdPerMillion = 0.5,
                completionUsdPerMillion = 2.0,
                supportsReasoning = false,
            )
        val livePort =
            FakeLiveProvidedCatalogPort(
                initialCatalog =
                    providedCatalogPort.snapshot.value.roster + liveModel,
            )
        return GetChatCapablePresetsUseCase(
            localRepo,
            apiRepo,
            authManager,
            enabledModelsPort,
            ObserveProvidedRosterUseCase(providedCatalogPort, livePort),
            byokEnabledModelsPort,
            localEnabledModelsPort,
            ObserveAccountPresenceUseCase(authManager, FakeSettingsPort()),
        )
    }

    @Test
    @DisplayName("ENC-1043 — seeded allowlist excludes unseen live models from presets")
    fun seededLiveCatalog_unseenModelStaysDisabled() =
        runTest {
            signIn()
            enabledModelsPort.seed(
                EnabledModelsState(
                    enabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                    isSeeded = true,
                ),
            )

            val presets = liveCatalogUseCase()().first()

            assertEquals(
                listOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                presets.providedAssets.map { it.modelId },
            )
        }

    @Test
    @DisplayName("ENC-1043 — unseeded presets intersect RC defaults with the live catalog")
    fun unseededLiveCatalog_defaultsIntersectLive() =
        runTest {
            signIn()

            val presets = liveCatalogUseCase()().first()

            assertEquals(
                listOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                presets.providedAssets.map { it.modelId },
            )
        }

    @Test
    @DisplayName("ENC-1043 — seeded user who enables a live-only model sees it in presets")
    fun seededLiveCatalog_enabledNewModelAppears() =
        runTest {
            signIn()
            enabledModelsPort.seed(
                EnabledModelsState(enabledModelIds = setOf("acme/new-model"), isSeeded = true),
            )

            val presets = liveCatalogUseCase()().first()

            assertEquals(listOf("acme/new-model"), presets.providedAssets.map { it.modelId })
        }

    @Test
    @DisplayName("ENC-1043 R1 — RC-only model absent from live catalog disappears from presets")
    fun seededLiveCatalog_rcOnlyModelDisappears() =
        runTest {
            signIn()
            enabledModelsPort.seed(
                EnabledModelsState(
                    enabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                    isSeeded = true,
                ),
            )
            val livePort =
                FakeLiveProvidedCatalogPort(
                    initialCatalog =
                        listOf(providedCatalogPort.snapshot.value.roster.first()),
                )
            val useCase =
                GetChatCapablePresetsUseCase(
                    localRepo,
                    apiRepo,
                    authManager,
                    enabledModelsPort,
                    ObserveProvidedRosterUseCase(providedCatalogPort, livePort),
                    byokEnabledModelsPort,
                    localEnabledModelsPort,
                    ObserveAccountPresenceUseCase(authManager, FakeSettingsPort()),
                )

            val presets = useCase().first()

            assertEquals(listOf("openai/gpt-5"), presets.providedAssets.map { it.modelId })
        }

    private fun localAsset(
        displayName: String,
        configId: String,
        sha256: String = "sha-$displayName",
        utilityType: UtilityType? = null,
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId(displayName),
                    displayName = displayName,
                    huggingFaceModelName = displayName,
                    remoteFileName = "$displayName.bin",
                    localFileName = "$displayName.bin",
                    sha256 = sha256,
                    sizeInBytes = 1L,
                    modelFileFormat = ModelFileFormat.GGUF,
                    source = DownloadSource.HUGGING_FACE,
                    utilityType = utilityType,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId(configId),
                        localModelId = LocalModelId(displayName),
                        displayName = displayName,
                        maxTokens = 2048,
                        contextWindow = 4096,
                        temperature = 0.7,
                        topP = 0.9,
                        topK = 40,
                        repetitionPenalty = 1.1,
                        systemPrompt = "",
                    ),
                ),
        )
}

private class FakeLocalModelPort : LocalModelPort {
    var assets: List<LocalModelAsset> = emptyList()

    override fun observeAllLocalAssets() = flowOf(assets)

    override suspend fun getAllLocalAssets(): List<LocalModelAsset> = assets

    override suspend fun clearAll() = Unit

    override suspend fun upsertLocalAsset(asset: LocalModelAsset): LocalModelId = asset.metadata.id

    override suspend fun upsertLocalConfiguration(config: LocalModelConfiguration): LocalModelConfigurationId = config.id

    override suspend fun saveLocalModelMetadata(metadata: LocalModelMetadata): LocalModelId = metadata.id

    override suspend fun deleteLocalModelMetadata(id: LocalModelId) = Unit

    override suspend fun saveConfiguration(config: LocalModelConfiguration): LocalModelConfigurationId = config.id

    override suspend fun deleteConfiguration(id: LocalModelConfigurationId) = Unit

    override suspend fun getConfigurationById(id: LocalModelConfigurationId): LocalModelConfiguration? = null

    override suspend fun getAllConfigurationsForAsset(localModelId: LocalModelId): List<LocalModelConfiguration> = emptyList()

    override suspend fun deleteAllConfigurationsForAsset(localModelId: LocalModelId) = Unit

    override suspend fun getSoftDeletedModels(): List<LocalModelAsset> = emptyList()

    override suspend fun getAssetById(id: LocalModelId): LocalModelAsset? = assets.find { it.metadata.id == id }

    override suspend fun getAssetByConfigId(configId: LocalModelConfigurationId): LocalModelAsset? =
        assets.find { asset -> asset.configurations.any { it.id == configId } }

    override suspend fun restoreSoftDeletedModel(
        id: LocalModelId,
        configurations: List<LocalModelConfiguration>,
    ): LocalModelAsset = assets.first { it.metadata.id == id }
}

private class FakeApiModelPort : ApiModelPort {
    var credentials: List<ApiCredentials> = emptyList()
    var configurations: List<ApiModelConfiguration> = emptyList()

    override fun observeAllCredentials() = flowOf(credentials)

    override fun observeAllConfigurations() = flowOf(configurations)

    override suspend fun getAllCredentials(): List<ApiCredentials> = credentials

    override suspend fun getAllCredentialAliases(): Set<String> = emptySet()

    override suspend fun getCredentialsById(id: ApiCredentialsId): ApiCredentials? = credentials.find { it.id == id }

    override suspend fun saveCredentials(
        credentials: ApiCredentials,
        apiKey: String,
        sourceCredentialAlias: String?,
    ): ApiCredentialsId = credentials.id

    override suspend fun findMatchingCredentials(
        provider: ApiProvider,
        baseUrl: String?,
        identityAlias: String?,
    ): ApiCredentials? = null

    override suspend fun deleteCredentials(id: ApiCredentialsId) = Unit

    override suspend fun getConfigurationsForCredentials(credentialsId: ApiCredentialsId): List<ApiModelConfiguration> =
        configurations.filter { it.apiCredentialsId == credentialsId }

    override suspend fun getConfigurationById(id: ApiModelConfigurationId): ApiModelConfiguration? = configurations.find { it.id == id }

    override suspend fun saveConfiguration(config: ApiModelConfiguration): ApiModelConfigurationId = config.id

    override suspend fun deleteConfiguration(id: ApiModelConfigurationId) = Unit

    override suspend fun deleteConfigurationsForCredentials(credentialsId: ApiCredentialsId) = Unit
}
