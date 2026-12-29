package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult
import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraft
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.byok.reusableCredentialsForProvider
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.util.SystemClock
import kotlin.reflect.full.memberProperties
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class ByokModelOnPresetSettingsRedTest {
    private val apiProviderUseCases = FakeSettingsApiProviderUseCases()
    private val deletionHelper =
        SettingsDeletionHelper(FakeSettingsDeletionUseCases(), ReassignmentOptionUiMapper(), FakeViewModelErrorHandler())
    private val errorHandler = FakeViewModelErrorHandler()
    private lateinit var coordinator: ByokProvidersCoordinator
    private lateinit var mapper: ApiModelAssetUiMapper
    private lateinit var uiStateFactory: SettingsUiStateFactory

    @BeforeEach
    fun setup() {
        coordinator =
            ByokProvidersCoordinator(
                apiProviderUseCases = apiProviderUseCases,
                deletionHelper = deletionHelper,
                apiModelAssetUiMapper = ApiModelAssetUiMapper(),
                errorHandler = errorHandler,
                loggingPort =
                    com.browntowndev.enclave.core.testing
                        .FakeLoggingPort(),
                operationOutcomeEmitter = OperationOutcomeEmitter(telemetry = FakeTelemetry(), clock = SystemClock(), loggingPort = FakeLoggingPort()),
                clock =
                    com.browntowndev.enclave.domain.util
                        .SystemClock(),
                enrollByokVaultCredentialUseCase = FakeEnrollByokVaultCredentialUseCase(),
                deleteByokVaultCredentialUseCase = FakeDeleteByokVaultCredentialUseCase(),
            )
        mapper = ApiModelAssetUiMapper()
        uiStateFactory =
            buildSettingsUiStateFactory(
                localModelAssetUiMapper = LocalModelAssetUiMapper(),
                apiModelAssetUiMapper = mapper,
                ttsProviderAssetUiMapper = TtsProviderAssetUiMapper(),
                mediaProviderAssetUiMapper = MediaProviderAssetUiMapper(),
                apiDiscoveryUiFilter = ApiDiscoveryUiFilter(),
                applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
                usageSpendUiMapper =
                    com.browntowndev.enclave.feature.settings.usage
                        .UsageSpendUiMapper(),
            )
    }

    @Test
    fun `SCN-UI-MAPPER-001 Asset Ui Mapper Omits Model`() {
        val asset =
            ApiModelAsset(
                credentials =
                    ApiCredentials(
                        id = ApiCredentialsId("1"),
                        displayName = "My OpenAI",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = "openai",
                    ),
                configurations = emptyList(),
            )
        val ui = mapper.map(asset)
        // The asset UI carries the credential identity only; model data lives on
        // the per-configuration UI (see MAPPER-002).
        assertEquals("1", ui.credentialsId)
        assertEquals("My OpenAI", ui.displayName)
        assertEquals(ApiProvider.OPENAI.toAssignmentUi(), ui.provider)
        assertEquals("openai", ui.credentialAlias)
        assertTrue(ui.configurations.isEmpty())
    }

    @Test
    fun `SCN-UI-MAPPER-002 Config Ui Mapper Includes Model`() {
        val config = apiConfiguration(modelId = "grok-4", isMultimodal = true)
        val ui = mapper.mapConfig(config)
        val modelId =
            ApiModelConfigUi::class
                .memberProperties
                .first { it.name == "modelId" }
                .getter
                .call(ui) as String
        val isMultimodal =
            ApiModelConfigUi::class
                .memberProperties
                .first { it.name == "isMultimodal" }
                .getter
                .call(ui) as Boolean
        assertEquals("grok-4", modelId)
        assertEquals(true, isMultimodal)
    }

    @Test
    fun `SCN-UI-CRED-001 Reusable Credential Subtitle Provider Only`() {
        val matching =
            ApiModelAssetUi(
                credentialsId = "1",
                displayName = "Work Key",
                provider = ApiProvider.OPENAI.toAssignmentUi(),
                baseUrl = null,
                credentialAlias = "openai-main",
                configurations = emptyList(),
            )
        val otherProvider = matching.copy(credentialsId = "2", provider = ApiProvider.XAI.toAssignmentUi(), credentialAlias = "xai-main")
        val blankAlias = matching.copy(credentialsId = "3", credentialAlias = "")

        val result =
            reusableCredentialsForProvider(
                provider = ApiProvider.OPENAI.toAssignmentUi(),
                apiAssets = listOf(matching, otherProvider, blankAlias),
            )

        assertEquals(1, result.size)
        val reusable = result.single()
        assertEquals("1", reusable.credentialsId)
        assertEquals("Work Key", reusable.displayName)
        // The subtitle is the provider label only — never a model id.
        assertEquals("OpenAI", reusable.providerLabel)
        assertFalse(reusable.providerLabel.contains("gpt"))
        assertEquals("openai-main", reusable.credentialAlias)
    }

    @Test
    fun `SCN-UI-COORD-001 Coordinator Invokes Test Use Case`() =
        runTest {
            val testUseCase = apiProviderUseCases.testApiProviderConnection
            testUseCase.result = Result.success(Unit)
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft =
                            ApiModelAssetUi(
                                credentialsId = "",
                                displayName = "Key",
                                provider = ApiProvider.OPENAI.toAssignmentUi(),
                                baseUrl = null,
                                credentialAlias = "",
                                configurations = emptyList(),
                            ),
                    ),
                )
            val currentApiKey = MutableStateFlow("sk-test")

            coordinator.onTestApiProviderConnection(this, apiState, currentApiKey, onShowSnackbar = {})
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeTestApiProviderConnectionUseCase.Args(
                        provider = ApiProvider.OPENAI,
                        currentApiKey = "sk-test",
                        credentialAlias = null,
                        baseUrl = null,
                    ),
                ),
                testUseCase.calls,
            )
        }

    @Test
    fun `SCN-UI-COORD-002 Fetch Models Uses Preset Model Id`() =
        runTest {
            val discover = apiProviderUseCases.discoverApiModels
            discover.result =
                ApiModelDiscoveryResult(
                    models = emptyList(),
                    scope =
                        com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope(
                            provider = ApiProvider.XAI,
                            baseUrl = "https://api.x.ai/v1",
                            credentialAlias = null,
                        ),
                )
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft =
                            ApiModelAssetUi(
                                credentialsId = "cred",
                                displayName = "xAI",
                                provider = ApiProvider.XAI.toAssignmentUi(),
                                baseUrl = "https://api.x.ai/v1",
                                credentialAlias = "alias",
                                configurations = emptyList(),
                            ),
                        presetDraft = presetUi(modelId = "grok-4"),
                    ),
                )
            val currentApiKey = MutableStateFlow("key")

            coordinator.onFetchApiModels(this, apiState, currentApiKey)
            advanceUntilIdle()

            assertEquals("grok-4", discover.calls.single().selectedModelId)
        }

    @Test
    fun `SCN-UI-COORD-003 Save Credentials Draft Credential Only`() =
        runTest {
            val saveDraft = apiProviderUseCases.saveApiProviderDraft
            saveDraft.result =
                Result.success(
                    com.browntowndev.enclave.application.usecase.settings.ApiProviderDraftSaveResult(
                        persistedAsset =
                            com.browntowndev.enclave.domain.model.config.ApiModelAsset(
                                credentials =
                                    com.browntowndev.enclave.domain.model.config.ApiCredentials(
                                        id = ApiCredentialsId("saved"),
                                        displayName = "My Key",
                                        provider = ApiProvider.OPENAI,
                                        credentialAlias = "openai",
                                    ),
                                configurations = emptyList(),
                            ),
                    ),
                )
            val apiState =
                MutableStateFlow(
                    ApiProvidersTransientState(
                        assetDraft =
                            ApiModelAssetUi(
                                credentialsId = "cred",
                                displayName = "My Key",
                                provider = ApiProvider.OPENAI.toAssignmentUi(),
                                baseUrl = null,
                                credentialAlias = "",
                                configurations = emptyList(),
                            ),
                    ),
                )
            val currentApiKey = MutableStateFlow("")

            coordinator.onSaveApiCredentials(this, apiState, currentApiKey, onSuccess = { _, _ -> }, onShowSnackbar = {})
            advanceUntilIdle()

            assertEquals(1, saveDraft.calls.size)
            val draftNames = ApiProviderDraft::class.memberProperties.map { it.name }.toSet()
            assertFalse("modelId" in draftNames)
            assertFalse("isMultimodal" in draftNames)
        }

    private fun presetUi(modelId: String): ApiModelConfigUi =
        ApiModelConfigUi(
            credentialsId = "cred",
            modelId = modelId,
        )

    private fun apiConfiguration(
        modelId: String,
        isMultimodal: Boolean,
    ): ApiModelConfiguration =
        ApiModelConfiguration(
            apiCredentialsId = ApiCredentialsId("cred"),
            modelId = modelId,
            isMultimodal = isMultimodal,
            displayName = "Preset",
        )
}
