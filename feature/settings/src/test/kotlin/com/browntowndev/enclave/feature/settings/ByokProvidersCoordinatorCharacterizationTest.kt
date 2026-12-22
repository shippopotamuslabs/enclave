package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope
import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraftSaveResult
import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.application.usecase.settings.PreparedModelDeletion
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * Characterization tests for the BYOK coordinator paths that diverge from the
 * shared provider-asset lifecycle (ENC-793 slice 12): preset-scoped discovery,
 * connection-test staleness, credential (not asset) save, and deletion-helper
 * routing. Pinned before the support migration so behavior is preserved.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class ByokProvidersCoordinatorCharacterizationTest {
    private val apiProviderUseCases = FakeSettingsApiProviderUseCases()
    private val deletionUseCases = FakeSettingsDeletionUseCases()
    private val errorHandler = FakeViewModelErrorHandler()

    private lateinit var coordinator: ByokProvidersCoordinator

    @BeforeEach
    fun setup() {
        coordinator = ByokProvidersCoordinator(
            apiProviderUseCases = apiProviderUseCases,
            deletionHelper = SettingsDeletionHelper(deletionUseCases, ReassignmentOptionUiMapper(), errorHandler),
            apiModelAssetUiMapper = ApiModelAssetUiMapper(),
            errorHandler = errorHandler,
            loggingPort = FakeLoggingPort(),
            emitOperationOutcomeUseCase =
                com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase(FakeTelemetryEventPort()),
            clock = SystemClock(),
        )
    }

    private fun asset(
        credentialsId: String = "cred-1",
        provider: ApiProvider = ApiProvider.OPENAI,
        baseUrl: String? = null,
        credentialAlias: String = "alias-1",
    ) = ApiModelAssetUi(
        credentialsId = credentialsId,
        displayName = "Asset",
        provider = provider.toAssignmentUi(),
        baseUrl = baseUrl,
        credentialAlias = credentialAlias,
        configurations = emptyList(),
    )

    @Test
    @Tag("characterization")
    fun `select clears preset key and connection state merges old preset model and does not fetch`() = runTest {
        val oldPreset = ApiModelConfigUi(credentialsId = "cred-1", modelId = "gpt-4o")
        val apiState = MutableStateFlow(
            ApiProvidersTransientState(
                presetDraft = oldPreset,
                selectedReusableApiCredentialAlias = "reuse",
                selectedReusableApiCredentialName = "Reuse",
                discoveredApiModels = listOf(DiscoveredApiModel(id = "stale")),
                discoveredApiModelScope = ApiModelDiscoveryScope(ApiProvider.OPENAI, "", null),
                connectionTestStatus = ApiConnectionTestStatus.SUCCESS,
                connectionTestFingerprint = "fp",
            ),
        )
        val currentApiKey = MutableStateFlow("secret")

        coordinator.onSelectApiProviderAsset(this, apiState, currentApiKey, asset())
        advanceUntilIdle()

        assertEquals(asset(), apiState.value.selectedAsset)
        assertEquals(asset(), apiState.value.assetDraft)
        assertNull(apiState.value.presetDraft)
        assertNull(apiState.value.selectedReusableApiCredentialAlias)
        assertNull(apiState.value.selectedReusableApiCredentialName)
        assertEquals(listOf("gpt-4o"), apiState.value.discoveredApiModels.map { it.id })
        assertEquals(ApiConnectionTestStatus.IDLE, apiState.value.connectionTestStatus)
        assertNull(apiState.value.connectionTestFingerprint)
        assertEquals("", currentApiKey.value)
        // Preset is nulled by select, so the re-entry fetch never fires.
        assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
    }

    @Test
    @Tag("characterization")
    fun `fetch without preset draft is a no-op`() = runTest {
        val apiState = MutableStateFlow(ApiProvidersTransientState(assetDraft = asset()))

        coordinator.onFetchApiModels(this, apiState, MutableStateFlow("sk-test"))
        advanceUntilIdle()

        assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
        assertFalse(apiState.value.isDiscoveringApiModels)
    }

    @Test
    @Tag("characterization")
    fun `fetch passes preset model and reusable alias filters chat models and applies scope`() = runTest {
        val scope = ApiModelDiscoveryScope(ApiProvider.OPENAI, "https://api.openai.com", "reuse")
        apiProviderUseCases.discoverApiModels.result = ApiModelDiscoveryResult(
            models = listOf(
                DiscoveredApiModel(id = "gpt-4o", isChatCapable = true),
                DiscoveredApiModel(id = "dall-e-3", isChatCapable = false),
            ),
            scope = scope,
            isTruncated = true,
        )
        val apiState = MutableStateFlow(
            ApiProvidersTransientState(
                assetDraft = asset(baseUrl = "https://api.openai.com", credentialAlias = "draft-alias"),
                presetDraft = ApiModelConfigUi(credentialsId = "cred-1", modelId = "gpt-4o"),
                selectedReusableApiCredentialAlias = "reuse",
            ),
        )

        coordinator.onFetchApiModels(this, apiState, MutableStateFlow(""))
        advanceUntilIdle()

        assertEquals(
            ApiModelDiscoveryRequest(ApiProvider.OPENAI, "", "reuse", "https://api.openai.com", "gpt-4o"),
            apiProviderUseCases.discoverApiModels.calls.single(),
        )
        assertEquals(listOf("gpt-4o"), apiState.value.discoveredApiModels.map { it.id })
        assertEquals(scope, apiState.value.discoveredApiModelScope)
        assertTrue(apiState.value.isDiscoveryTruncated)
        assertFalse(apiState.value.isDiscoveringApiModels)
    }

    @Test
    @Tag("characterization")
    fun `fetch with blank key and no credential alias is a no-op`() = runTest {
        val apiState = MutableStateFlow(
            ApiProvidersTransientState(
                assetDraft = asset(credentialAlias = ""),
                presetDraft = ApiModelConfigUi(credentialsId = "cred-1", modelId = "gpt-4o"),
            ),
        )

        coordinator.onFetchApiModels(this, apiState, MutableStateFlow("  "))
        advanceUntilIdle()

        assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
        assertFalse(apiState.value.isDiscoveringApiModels)
    }

    @Test
    @Tag("characterization")
    fun `fieldChange scope change clears discovery and reusable credential without fetching`() = runTest {
        val preset = ApiModelConfigUi(credentialsId = "cred-1", modelId = "claude-sonnet")
        val apiState = MutableStateFlow(
            ApiProvidersTransientState(
                assetDraft = asset(),
                presetDraft = preset,
                selectedReusableApiCredentialAlias = "reuse",
                selectedReusableApiCredentialName = "Reuse",
                discoveredApiModels = listOf(DiscoveredApiModel(id = "stale")),
                discoveredApiModelScope = ApiModelDiscoveryScope(ApiProvider.OPENAI, "", null),
            ),
        )

        coordinator.onApiProviderAssetDraftChange(
            this, apiState, MutableStateFlow(""),
            asset(provider = ApiProvider.ANTHROPIC),
        )
        advanceUntilIdle()

        assertEquals(ApiProvider.ANTHROPIC.toAssignmentUi(), apiState.value.assetDraft?.provider)
        assertNull(apiState.value.selectedReusableApiCredentialAlias)
        assertNull(apiState.value.selectedReusableApiCredentialName)
        assertEquals(listOf("claude-sonnet"), apiState.value.discoveredApiModels.map { it.id })
        assertNull(apiState.value.discoveredApiModelScope)
        assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
    }

    @Test
    @Tag("characterization")
    fun `fieldChange same scope keeps discovery and invalidates stale connection success`() = runTest {
        val apiState = MutableStateFlow(
            ApiProvidersTransientState(
                assetDraft = asset(baseUrl = "https://api.openai.com"),
                discoveredApiModels = listOf(DiscoveredApiModel(id = "gpt-4o")),
                discoveredApiModelScope = ApiModelDiscoveryScope(ApiProvider.OPENAI, "https://api.openai.com", "alias-1"),
                connectionTestStatus = ApiConnectionTestStatus.SUCCESS,
                connectionTestFingerprint = "some-other-fingerprint",
            ),
        )

        coordinator.onApiProviderAssetDraftChange(
            this, apiState, MutableStateFlow("sk-test"),
            asset(baseUrl = "https://api.openai.com "),
        )
        advanceUntilIdle()

        assertEquals(listOf("gpt-4o"), apiState.value.discoveredApiModels.map { it.id })
        assertEquals(
            ApiModelDiscoveryScope(ApiProvider.OPENAI, "https://api.openai.com", "alias-1"),
            apiState.value.discoveredApiModelScope,
        )
        assertEquals(ApiConnectionTestStatus.IDLE, apiState.value.connectionTestStatus)
        assertNull(apiState.value.connectionTestFingerprint)
        assertTrue(apiProviderUseCases.discoverApiModels.calls.isEmpty())
    }

    @Test
    @Tag("characterization")
    fun `save credentials uses reusable alias when key blank and does not reset state`() = runTest {
        val persisted = ApiModelAsset(
            credentials = ApiCredentials(
                id = ApiCredentialsId("saved-cred"),
                displayName = "OpenAI",
                provider = ApiProvider.OPENAI,
                credentialAlias = "openai-alias",
            ),
            configurations = emptyList(),
        )
        val createdPreset = ApiModelConfiguration(
            id = ApiModelConfigurationId("preset-1"),
            apiCredentialsId = ApiCredentialsId("saved-cred"),
            modelId = "gpt-4o",
            displayName = "GPT-4o",
        )
        apiProviderUseCases.saveApiProviderDraft.result = Result.success(
            ApiProviderDraftSaveResult(
                persistedAsset = persisted,
                createdPreset = createdPreset,
                linkedExistingAssetDisplayName = "Existing",
            ),
        )
        val apiState = MutableStateFlow(
            ApiProvidersTransientState(
                assetDraft = asset(credentialsId = "", credentialAlias = "draft-alias"),
                selectedReusableApiCredentialAlias = "reuse",
                connectionTestStatus = ApiConnectionTestStatus.SUCCESS,
                connectionTestFingerprint = "fp",
            ),
        )
        val currentApiKey = MutableStateFlow("")
        var successAsset: ApiModelAssetUi? = null
        var successPreset: ApiModelConfigUi? = null
        var snackbar: String? = null

        coordinator.onSaveApiCredentials(
            scope = this,
            apiState = apiState,
            currentApiKey = currentApiKey,
            onSuccess = { a, p -> successAsset = a; successPreset = p },
            onShowSnackbar = { snackbar = it },
        )
        advanceUntilIdle()

        val call = apiProviderUseCases.saveApiProviderDraft.calls.single()
        assertEquals("reuse", call.sourceCredentialAlias)
        assertEquals(ApiCredentialsId(""), call.id)
        assertEquals("saved-cred", apiState.value.selectedAsset?.credentialsId)
        assertEquals("saved-cred", apiState.value.assetDraft?.credentialsId)
        assertEquals("preset-1", successPreset?.id)
        assertEquals("saved-cred", successAsset?.credentialsId)
        assertEquals(ApiModelDiscoveryScope(ApiProvider.OPENAI, "", "openai-alias"), apiState.value.discoveredApiModelScope)
        assertEquals(ApiConnectionTestStatus.IDLE, apiState.value.connectionTestStatus)
        assertNull(apiState.value.connectionTestFingerprint)
        assertNull(apiState.value.selectedReusableApiCredentialAlias)
        assertEquals("Automatically linked to \"Existing\" API Model", snackbar)
        assertEquals("", currentApiKey.value)
    }

    @Test
    @Tag("characterization")
    fun `delete asset routes through deletion helper with ApiProvider target`() = runTest {
        deletionUseCases.prepareModelDeletion.result = PreparedModelDeletion.BlockedLastModel
        val deletionState = MutableStateFlow(DeletionTransientState())
        var succeeded = false

        coordinator.onDeleteApiModelAsset(this, deletionState, ApiCredentialsId("cred-9")) { succeeded = true }
        advanceUntilIdle()

        assertEquals(
            listOf(ModelDeletionTarget.ApiProvider(ApiCredentialsId("cred-9"))),
            deletionUseCases.prepareModelDeletion.calls,
        )
        assertTrue(deletionState.value.showLastModelAlert)
        assertFalse(succeeded)
    }

    @Test
    @Tag("characterization")
    fun `startCreate clears discovery preset and connection state`() = runTest {
        val apiState = MutableStateFlow(
            ApiProvidersTransientState(
                selectedAsset = asset(),
                assetDraft = asset(),
                presetDraft = ApiModelConfigUi(modelId = "gpt-4o"),
                discoveredApiModels = listOf(DiscoveredApiModel(id = "gpt-4o")),
                discoveredApiModelScope = ApiModelDiscoveryScope(ApiProvider.OPENAI, "", null),
                connectionTestStatus = ApiConnectionTestStatus.SUCCESS,
                connectionTestFingerprint = "fp",
            ),
        )

        coordinator.onStartCreateApiModelAsset(apiState)

        assertNull(apiState.value.selectedAsset)
        assertEquals("", apiState.value.assetDraft?.credentialsId)
        assertEquals(ApiProvider.OPENAI.toAssignmentUi(), apiState.value.assetDraft?.provider)
        assertTrue(apiState.value.discoveredApiModels.isEmpty())
        assertNull(apiState.value.discoveredApiModelScope)
        assertNull(apiState.value.presetDraft)
        assertEquals(ApiConnectionTestStatus.IDLE, apiState.value.connectionTestStatus)
        assertNull(apiState.value.connectionTestFingerprint)
    }
}
