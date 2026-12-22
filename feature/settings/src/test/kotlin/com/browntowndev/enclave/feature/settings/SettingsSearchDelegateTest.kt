package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SettingsSearchDelegateTest {
    private val preferencesUseCases = FakeSettingsPreferencesUseCases()
    private val cloudSyncPort = com.browntowndev.enclave.core.testing.FakeCloudSyncPort()
    private val errorHandler = FakeViewModelErrorHandler()
    private val delegate =
        SettingsSearchDelegate(
            preferencesUseCases = preferencesUseCases,
            cloudSyncControlUseCase = com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase(cloudSyncPort),
            errorHandler = errorHandler,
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
                currentTavilyApiKey = MutableStateFlow(""),
                currentExaApiKey = MutableStateFlow(""),
                isSignedIn = false,
                onSuccess = {},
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
                currentTavilyApiKey = MutableStateFlow(""),
                currentExaApiKey = MutableStateFlow(""),
                isSignedIn = true,
                onSuccess = { saved = true },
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
                currentTavilyApiKey = MutableStateFlow(""),
                currentExaApiKey = MutableStateFlow(""),
                isSignedIn = true,
                onSuccess = { saved = true },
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
                currentTavilyApiKey = MutableStateFlow(""),
                currentExaApiKey = MutableStateFlow(""),
                isSignedIn = false,
                onSuccess = { saved = true },
            )

            assertEquals(
                "A Tavily API key is required to enable web search with Tavily",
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
                isSignedIn = true,
                onSuccess = { saved = true },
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
                isSignedIn = false,
                onSuccess = { saved = true },
            )

            assertEquals(
                "An X API key is required to enable X search",
                errorHandler.handledThrowables.single().message,
            )
            assertEquals(emptyList<Boolean>(), preferencesUseCases.updateXSearchEnabled.calls)
            assertEquals(false, saved)
        }
}
