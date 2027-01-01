package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class SettingsSearchDelegateTest {
    private val preferencesUseCases = FakeSettingsPreferencesUseCases()
    private val cloudSyncPort =
        com.browntowndev.enclave.core.testing
            .FakeCloudSyncPort()
    private val errorHandler = FakeViewModelErrorHandler()
    private val vaultPort =
        com.browntowndev.enclave.core.testing
            .FakeByokVaultPort()
    private val delegate =
        SettingsSearchDelegate(
            preferencesUseCases = preferencesUseCases,
            cloudSyncControlUseCase =
                com.browntowndev.enclave.application.usecase.sync
                    .CloudSyncControlUseCase(cloudSyncPort),
            errorHandler = errorHandler,
            enrollVaultCredentialByServerIdUseCase =
                com.browntowndev.enclave.application.usecase.byok
                    .EnrollVaultCredentialByServerIdUseCaseImpl(vaultPort),
            deleteByokVaultCredentialUseCase =
                com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCaseImpl(
                    vaultPort,
                ),
        )

    @BeforeEach
    fun setup() {
    }

    @Test
    fun `onSaveSearchSkillSettings flushes pending search tool settings to cloud`() =
        runTest {
            val transient = MutableStateFlow(SearchSkillTransientState(enabled = true, selectedProvider = SearchProviderUi.TAVILY))
            val editor =
                SearchSkillEditorUiState(
                    enabled = false,
                    selectedProvider = SearchProviderUi.EXA,
                    tavilyKeyPresent = true,
                    exaKeyPresent = false,
                )

            delegate.onSaveSearchSkillSettings(
                scope = this,
                searchSkillEditorState = editor,
                transientSearchSkillState = transient,
                keyFlows =
                    SearchSkillKeyFlows(
                        currentTavilyApiKey = MutableStateFlow(""),
                        currentExaApiKey = MutableStateFlow(""),
                    ),
                callbacks =
                    SearchSkillSaveCallbacks(
                        isSignedIn = true,
                        onSuccess = {},
                    ),
            )

            advanceUntilIdle()

            assertEquals(1, cloudSyncPort.count("triggerSync"))
        }

    @Test
    fun `onSaveSearchSkillSettings signed-in with blank Tavily key saves enabled`() =
        runTest {
            val transient = MutableStateFlow(SearchSkillTransientState(enabled = true, selectedProvider = SearchProviderUi.TAVILY))
            val editor =
                SearchSkillEditorUiState(
                    enabled = false,
                    selectedProvider = SearchProviderUi.TAVILY,
                    tavilyKeyPresent = false,
                    exaKeyPresent = false,
                )
            var saved = false

            delegate.onSaveSearchSkillSettings(
                scope = this,
                searchSkillEditorState = editor,
                transientSearchSkillState = transient,
                keyFlows =
                    SearchSkillKeyFlows(
                        currentTavilyApiKey = MutableStateFlow(""),
                        currentExaApiKey = MutableStateFlow(""),
                    ),
                callbacks =
                    SearchSkillSaveCallbacks(
                        isSignedIn = true,
                        onSuccess = { saved = true },
                    ),
            )

            advanceUntilIdle()

            assertEquals(listOf(true), preferencesUseCases.updateSearchEnabled.calls)
            assertEquals(true, saved)
        }

    @Test
    fun `onSaveSearchSkillSettings signed-in with blank Exa key saves enabled`() =
        runTest {
            val transient = MutableStateFlow(SearchSkillTransientState(enabled = true, selectedProvider = SearchProviderUi.EXA))
            val editor =
                SearchSkillEditorUiState(
                    enabled = false,
                    selectedProvider = SearchProviderUi.EXA,
                    tavilyKeyPresent = false,
                    exaKeyPresent = false,
                )
            var saved = false

            delegate.onSaveSearchSkillSettings(
                scope = this,
                searchSkillEditorState = editor,
                transientSearchSkillState = transient,
                keyFlows =
                    SearchSkillKeyFlows(
                        currentTavilyApiKey = MutableStateFlow(""),
                        currentExaApiKey = MutableStateFlow(""),
                    ),
                callbacks =
                    SearchSkillSaveCallbacks(
                        isSignedIn = true,
                        onSuccess = { saved = true },
                    ),
            )

            advanceUntilIdle()

            assertEquals(listOf(true), preferencesUseCases.updateSearchEnabled.calls)
            assertEquals(true, saved)
        }

    @Test
    fun `onSaveSearchSkillSettings signed-out with blank Tavily key is rejected`() =
        runTest {
            val transient = MutableStateFlow(SearchSkillTransientState(enabled = true, selectedProvider = SearchProviderUi.TAVILY))
            val editor =
                SearchSkillEditorUiState(
                    enabled = false,
                    selectedProvider = SearchProviderUi.TAVILY,
                    tavilyKeyPresent = false,
                    exaKeyPresent = false,
                )
            var saved = false

            delegate.onSaveSearchSkillSettings(
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                searchSkillEditorState = editor,
                transientSearchSkillState = transient,
                keyFlows =
                    SearchSkillKeyFlows(
                        currentTavilyApiKey = MutableStateFlow(""),
                        currentExaApiKey = MutableStateFlow(""),
                    ),
                callbacks =
                    SearchSkillSaveCallbacks(
                        isSignedIn = false,
                        onSuccess = { saved = true },
                    ),
            )

            assertEquals(
                "Sign in to use web search.",
                errorHandler.handledThrowables.single().message,
            )
            assertEquals(emptyList<Boolean>(), preferencesUseCases.updateSearchEnabled.calls)
            assertEquals(false, saved)
        }

    @Test
    fun `onSaveXSearchSettings signed-in with blank X key saves enabled`() =
        runTest {
            val transient = MutableStateFlow(XSearchTransientState(enabled = true))
            val editor = XSearchEditorUiState(enabled = false, apiKeyPresent = false)
            var saved = false

            delegate.onSaveXSearchSettings(
                scope = this,
                xSearchEditorState = editor,
                transientXSearchState = transient,
                currentXApiKey = MutableStateFlow(""),
                callbacks =
                    XSearchSaveCallbacks(
                        isSignedIn = true,
                        onSuccess = { saved = true },
                    ),
            )

            advanceUntilIdle()

            assertEquals(listOf(true), preferencesUseCases.updateXSearchEnabled.calls)
            assertEquals(true, saved)
        }

    @Test
    fun `onSaveXSearchSettings signed-out with blank X key is rejected`() =
        runTest {
            val transient = MutableStateFlow(XSearchTransientState(enabled = true))
            val editor = XSearchEditorUiState(enabled = false, apiKeyPresent = false)
            var saved = false

            delegate.onSaveXSearchSettings(
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                xSearchEditorState = editor,
                transientXSearchState = transient,
                currentXApiKey = MutableStateFlow(""),
                callbacks =
                    XSearchSaveCallbacks(
                        isSignedIn = false,
                        onSuccess = { saved = true },
                    ),
            )

            assertEquals(
                "Sign in to use X search.",
                errorHandler.handledThrowables.single().message,
            )
            assertEquals(emptyList<Boolean>(), preferencesUseCases.updateXSearchEnabled.calls)
            assertEquals(false, saved)
        }

    @Test
    fun `typed Tavily key enrolls into the vault and only the marker is stored`() =
        runTest {
            val transient = MutableStateFlow(SearchSkillTransientState(enabled = true, selectedProvider = SearchProviderUi.TAVILY))
            val editor =
                SearchSkillEditorUiState(
                    enabled = false,
                    selectedProvider = SearchProviderUi.TAVILY,
                    tavilyKeyPresent = false,
                    exaKeyPresent = false,
                )
            var saved = false

            delegate.onSaveSearchSkillSettings(
                scope = this,
                searchSkillEditorState = editor,
                transientSearchSkillState = transient,
                keyFlows =
                    SearchSkillKeyFlows(
                        currentTavilyApiKey = MutableStateFlow("tvly-secret-key"),
                        currentExaApiKey = MutableStateFlow(""),
                    ),
                callbacks =
                    SearchSkillSaveCallbacks(
                        isSignedIn = true,
                        onSuccess = { saved = true },
                    ),
            )

            advanceUntilIdle()

            assertEquals(1, vaultPort.enrollByServerIdCalls.size)
            val call = vaultPort.enrollByServerIdCalls.single()
            assertEquals("tavily", call.first)
            assertEquals("tvly-secret-key", call.third)
            assertEquals(listOf("vaulted:cred-server-1"), preferencesUseCases.saveTavilyApiKey.calls)
            assertEquals(listOf(true), preferencesUseCases.updateSearchEnabled.calls)
            assertEquals(true, saved)
        }

    @Test
    fun `typed X key enrolls with the server provider id`() =
        runTest {
            val transient = MutableStateFlow(XSearchTransientState(enabled = true))
            val editor = XSearchEditorUiState(enabled = false, apiKeyPresent = false)
            var saved = false

            delegate.onSaveXSearchSettings(
                scope = this,
                xSearchEditorState = editor,
                transientXSearchState = transient,
                currentXApiKey = MutableStateFlow("x-secret-key"),
                callbacks =
                    XSearchSaveCallbacks(
                        isSignedIn = true,
                        onSuccess = { saved = true },
                    ),
            )

            advanceUntilIdle()

            assertEquals(1, vaultPort.enrollByServerIdCalls.size)
            assertEquals("xai-x", vaultPort.enrollByServerIdCalls.single().first)
            assertEquals(listOf("vaulted:cred-server-1"), preferencesUseCases.saveXApiKey.calls)
            assertEquals(true, saved)
        }

    @Test
    fun `blank tavily key change throw records bounded error context (ENC-1184)`() =
        runTest {
            delegate.searchSkillKeyHandler.onTavilyApiKeyChange(
                scope = CoroutineScope(coroutineContext + SupervisorJob()),
                currentTavilyApiKey = MutableStateFlow(""),
                searchSkillState = MutableStateFlow(SearchSkillTransientState()),
                persistedSettings = flow { throw IllegalStateException("prefs boom") },
                key = "",
            )
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("settings.search.tavilyKey.change", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("Failed to update Tavily API key", request.devMessage)
        }

    @Test
    fun `blank exa key change disables search when no key is stored`() =
        runTest {
            val key = MutableStateFlow("stale")
            val search = MutableStateFlow(SearchSkillTransientState(enabled = true))

            delegate.searchSkillKeyHandler.onExaApiKeyChange(
                scope = this,
                currentExaApiKey = key,
                searchSkillState = search,
                persistedSettings = MutableStateFlow(SettingsData(exaKeyPresent = false)),
                key = "",
            )
            advanceUntilIdle()

            assertEquals("", key.value)
            assertEquals(false, search.value.enabled)
        }

    @Test
    fun `blank exa key change keeps search when a key is already stored`() =
        runTest {
            val search = MutableStateFlow(SearchSkillTransientState(enabled = true))

            delegate.searchSkillKeyHandler.onExaApiKeyChange(
                scope = this,
                currentExaApiKey = MutableStateFlow(""),
                searchSkillState = search,
                persistedSettings = MutableStateFlow(SettingsData(exaKeyPresent = true)),
                key = "",
            )
            advanceUntilIdle()

            assertEquals(true, search.value.enabled)
        }

    @Test
    fun `blank exa key change throw records bounded error context`() =
        runTest {
            delegate.searchSkillKeyHandler.onExaApiKeyChange(
                scope = CoroutineScope(coroutineContext + SupervisorJob()),
                currentExaApiKey = MutableStateFlow(""),
                searchSkillState = MutableStateFlow(SearchSkillTransientState()),
                persistedSettings = flow { throw IllegalStateException("prefs boom") },
                key = "",
            )
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("settings.search.exaKey.change", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("Failed to update Exa API key", request.devMessage)
        }

    @Test
    fun `onSaveXSearchSettings uses persisted enabled when the sheet has no draft`() =
        runTest {
            val transient = MutableStateFlow(XSearchTransientState())
            var saved = false

            delegate.onSaveXSearchSettings(
                scope = this,
                persistedSettings = MutableStateFlow(SettingsData(xSearchEnabled = true)),
                transientXSearchState = transient,
                currentXApiKey = MutableStateFlow(""),
                callbacks =
                    XSearchPersistedSaveCallbacks(
                        isSignedInProvider = { true },
                        onSuccess = { saved = true },
                    ),
            )
            advanceUntilIdle()

            assertEquals(listOf(true), preferencesUseCases.updateXSearchEnabled.calls)
            assertEquals(true, saved)
            assertEquals(XSearchTransientState(), transient.value)
        }

    @Test
    fun `onSaveXSearchSettings evaluates the signed-in provider after the persisted read`() =
        runTest {
            var signedIn = false
            val transient = MutableStateFlow(XSearchTransientState())
            var saved = false

            delegate.onSaveXSearchSettings(
                scope = this,
                persistedSettings =
                    flow {
                        signedIn = true
                        emit(SettingsData(xSearchEnabled = true))
                    },
                transientXSearchState = transient,
                currentXApiKey = MutableStateFlow(""),
                callbacks =
                    XSearchPersistedSaveCallbacks(
                        isSignedInProvider = { signedIn },
                        onSuccess = { saved = true },
                    ),
            )
            advanceUntilIdle()

            assertEquals(listOf(true), preferencesUseCases.updateXSearchEnabled.calls)
            assertEquals(true, saved)
        }

    @Test
    fun `onSaveXSearchSettings persisted read throw records the save tag`() =
        runTest {
            delegate.onSaveXSearchSettings(
                scope = CoroutineScope(coroutineContext + SupervisorJob()),
                persistedSettings = flow { throw IllegalStateException("prefs boom") },
                transientXSearchState = MutableStateFlow(XSearchTransientState(enabled = true)),
                currentXApiKey = MutableStateFlow(""),
                callbacks =
                    XSearchPersistedSaveCallbacks(
                        isSignedInProvider = { true },
                        onSuccess = {},
                    ),
            )
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("settings.search.x.save", request.operationName)
            assertEquals("Failed to save X search settings", request.devMessage)
        }
}
