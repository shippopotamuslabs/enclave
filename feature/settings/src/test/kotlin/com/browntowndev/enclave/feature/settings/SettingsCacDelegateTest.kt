package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.cac.CacConnectionTestRequest
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.TestCacConnectionUseCase
import com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase
import com.browntowndev.enclave.core.testing.FakeCacConnectionTesterPort
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.ui.cac.cacDiagnosticCopy
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.cacDaemonHost
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SettingsCacDelegateTest {
    private val preferencesUseCases = FakeSettingsPreferencesUseCases()
    private val cloudSyncPort = FakeCloudSyncPort()
    private val errorHandler = FakeViewModelErrorHandler()
    private val settingsPort = FakeSettingsPort()
    private val credentialPort = FakeCacCredentialPort()
    private val testerPort = FakeCacConnectionTesterPort()
    private val delegate =
        SettingsCacDelegate(
            preferencesUseCases = preferencesUseCases,
            cloudSyncControlUseCase = CloudSyncControlUseCase(cloudSyncPort),
            testCacConnectionUseCase = TestCacConnectionUseCase(settingsPort, credentialPort, testerPort),
            errorHandler = errorHandler,
        )

    @Test
    fun `buildCacEditorUiState overlays transient edits on persisted config`() =
        runTest {
            val persisted =
                SettingsData(
                    cacConfig =
                        CacConfig(
                            daemonUrl = "https://stored.example.com",
                            defaultEnvironment = "stratum",
                            defaultProject = "stored-project",
                        ),
                    cacPasswordPresent = true,
                )
            val transient =
                CacTransientState(
                    url = "https://edited.example.com",
                    defaultProject = "edited-project",
                )

            val editor = delegate.buildCacEditorUiState(persisted, transient, currentPassword = "typed")

            assertEquals("https://edited.example.com", editor.url)
            assertEquals("stratum", editor.defaultEnvironment)
            assertEquals("edited-project", editor.defaultProject)
            assertEquals("typed", editor.currentPassword)
            assertEquals(true, editor.passwordPresent)
        }

    @Test
    fun `fingerprint trims inputs and uses a stable sentinel for the stored password`() {
        val entered = cacConnectionFingerprint(" https://a.example.com ", " secret ", passwordPresent = true)
        val storedOnly = cacConnectionFingerprint("https://a.example.com", "", passwordPresent = true)
        val storedOnlyAgain = cacConnectionFingerprint("https://a.example.com", "  ", passwordPresent = true)
        val absent = cacConnectionFingerprint("https://a.example.com", "", passwordPresent = false)

        assertEquals("https://a.example.com|secret", entered)
        assertEquals(storedOnly, storedOnlyAgain)
        assertNotEquals(entered, storedOnly)
        assertNotEquals(storedOnly, absent)
    }

    @Test
    fun `onSaveCacSettings persists config and entered password and triggers sync`() =
        runTest {
            val editor =
                CacEditorUiState(
                    url = "https://daemon.example.com",
                    currentPassword = "secret",
                    defaultEnvironment = "stratum",
                    defaultProject = "cac-live-test",
                )
            val currentPassword = MutableStateFlow(" secret ")

            delegate.onSaveCacSettings(this, "test", editor, currentPassword, onSuccess = {})
            advanceUntilIdle()

            assertEquals(
                listOf(CacConfig("https://daemon.example.com", "stratum", "cac-live-test")),
                preferencesUseCases.saveCacConfig.calls,
            )
            assertEquals(listOf("secret"), preferencesUseCases.saveCacMcpPassword.calls)
            assertEquals(1, cloudSyncPort.count("triggerSync"))
            assertEquals("", currentPassword.value)
        }

    @Test
    fun `onRemoveCacSettings clears credentials and config, resets transient state`() =
        runTest {
            val cacState = MutableStateFlow(CacTransientState(url = "https://a.example.com"))
            val currentPassword = MutableStateFlow("secret")
            var succeeded = false

            delegate.onRemoveCacSettings(this, "test", cacState, currentPassword, onSuccess = { succeeded = true })
            advanceUntilIdle()

            assertEquals(1, preferencesUseCases.clearCacMcpPassword.callCount)
            assertEquals(1, preferencesUseCases.clearCacConfig.callCount)
            assertEquals(CacTransientState(), cacState.value)
            assertEquals("", currentPassword.value)
            assertEquals(true, succeeded)
        }

    @Test
    fun `onClearCacMcpPassword invalidates a successful connection test`() =
        runTest {
            val cacState =
                MutableStateFlow(
                    CacTransientState(
                        connectionTestStatus = CacConnectionTestStatus.SUCCESS,
                        connectionTestFingerprint = "https://a.example.com|secret",
                    ),
                )
            val currentPassword = MutableStateFlow("secret")

            delegate.onClearCacMcpPassword(this, "test", cacState, currentPassword)
            advanceUntilIdle()

            assertEquals(1, preferencesUseCases.clearCacMcpPassword.callCount)
            assertEquals("", currentPassword.value)
            assertEquals(CacConnectionTestStatus.IDLE, cacState.value.connectionTestStatus)
            assertEquals(null, cacState.value.connectionTestFingerprint)
        }

    private suspend fun seedStoredConnection(defaultEnvironment: String = "stratum") {
        settingsPort.seed(
            SettingsData(
                cacConfig = CacConfig(daemonUrl = "https://daemon.example.com", defaultEnvironment = defaultEnvironment),
                cacPasswordPresent = true,
            ),
        )
        credentialPort.saveCacMcpPassword("stored-secret")
    }

    private fun env(name: String) = CacEnvironmentInfo(name = name, status = CacEnvironmentStatus.PUBLISHED)

    @Test
    fun `onCacTestConnection success populates environments preserves selection and fingerprints`() =
        runTest {
            seedStoredConnection()
            testerPort.nextResult = CacConnectionTestResult.Success(environments = listOf(env("stratum"), env("default")))
            val persisted = settingsPort.settingsFlow.first()
            val cacState = MutableStateFlow(CacTransientState())
            val currentPassword = MutableStateFlow("")
            val editor = delegate.buildCacEditorUiState(persisted, cacState.value, "")
            val snackbar = mutableListOf<String>()

            delegate.onCacTestConnection(this, "test", cacState, currentPassword, editor) { snackbar += it }
            advanceUntilIdle()

            val state = cacState.value
            assertEquals(CacConnectionTestStatus.SUCCESS, state.connectionTestStatus)
            assertEquals(listOf("stratum", "default"), state.environments)
            assertEquals(null, state.defaultEnvironment)
            assertEquals(null, state.connectionTestDiagnostic)
            assertEquals(
                cacConnectionFingerprint("https://daemon.example.com", "", passwordPresent = true),
                state.connectionTestFingerprint,
            )
            assertEquals(
                listOf(CacConnectionTestRequest(url = "https://daemon.example.com", enteredPassword = null)),
                testerPort.requests,
            )
            assertTrue(snackbar.isEmpty())
        }

    @Test
    fun `onCacTestConnection clears the saved selection when the daemon no longer lists it`() =
        runTest {
            seedStoredConnection(defaultEnvironment = "gone")
            testerPort.nextResult = CacConnectionTestResult.Success(environments = listOf(env("stratum")))
            val persisted = settingsPort.settingsFlow.first()
            val cacState = MutableStateFlow(CacTransientState())
            val editor = delegate.buildCacEditorUiState(persisted, cacState.value, "")

            delegate.onCacTestConnection(this, "test", cacState, MutableStateFlow(""), editor) {}
            advanceUntilIdle()

            assertEquals("", cacState.value.defaultEnvironment)
            assertEquals("", delegate.buildCacEditorUiState(persisted, cacState.value, "").defaultEnvironment)
        }

    @Test
    fun `onCacTestConnection failure lands IDLE with the diagnostic and a snackbar copy`() =
        runTest {
            seedStoredConnection()
            testerPort.nextResult = CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED)
            val persisted = settingsPort.settingsFlow.first()
            val cacState = MutableStateFlow(CacTransientState())
            val editor = delegate.buildCacEditorUiState(persisted, cacState.value, "")
            val snackbar = mutableListOf<String>()

            delegate.onCacTestConnection(this, "test", cacState, MutableStateFlow(""), editor) { snackbar += it }
            advanceUntilIdle()

            assertEquals(CacConnectionTestStatus.IDLE, cacState.value.connectionTestStatus)
            assertEquals(CacConnectionDiagnosticUi.UNAUTHORIZED, cacState.value.connectionTestDiagnostic)
            assertEquals(null, cacState.value.connectionTestFingerprint)
            assertEquals(listOf(cacDiagnosticCopy(CacConnectionDiagnostic.UNAUTHORIZED, "daemon.example.com")), snackbar)
        }

    @Test
    fun `onCacTestConnection degraded success keeps SUCCESS and surfaces the env-list note`() =
        runTest {
            seedStoredConnection()
            testerPort.nextResult =
                CacConnectionTestResult.Success(
                    environments = emptyList(),
                    diagnostic = CacConnectionDiagnostic.ENV_LIST_FAILED,
                )
            val persisted = settingsPort.settingsFlow.first()
            val cacState = MutableStateFlow(CacTransientState())
            val editor = delegate.buildCacEditorUiState(persisted, cacState.value, "")
            val snackbar = mutableListOf<String>()

            delegate.onCacTestConnection(this, "test", cacState, MutableStateFlow(""), editor) { snackbar += it }
            advanceUntilIdle()

            assertEquals(CacConnectionTestStatus.SUCCESS, cacState.value.connectionTestStatus)
            assertEquals(CacConnectionDiagnosticUi.ENV_LIST_FAILED, cacState.value.connectionTestDiagnostic)
            assertEquals(listOf(cacDiagnosticCopy(CacConnectionDiagnostic.ENV_LIST_FAILED, "daemon.example.com")), snackbar)
        }

    @Test
    fun `onCacTestConnection forwards the draft url and entered password`() =
        runTest {
            testerPort.nextResult = CacConnectionTestResult.Success(environments = listOf(env("stratum")))
            val cacState = MutableStateFlow(CacTransientState())
            val editor =
                CacEditorUiState(
                    url = "https://other.example.com",
                    currentPassword = "entered-secret",
                )

            delegate.onCacTestConnection(this, "test", cacState, MutableStateFlow("entered-secret"), editor) {}
            advanceUntilIdle()

            assertEquals(
                listOf(CacConnectionTestRequest(url = "https://other.example.com", enteredPassword = "entered-secret")),
                testerPort.requests,
            )
        }

    @Test
    fun `onCacTestConnection with nothing configured never calls the tester`() =
        runTest {
            val cacState = MutableStateFlow(CacTransientState())

            delegate.onCacTestConnection(this, "test", cacState, MutableStateFlow(""), CacEditorUiState()) {}
            advanceUntilIdle()

            assertTrue(testerPort.requests.isEmpty())
            assertEquals(CacConnectionTestStatus.IDLE, cacState.value.connectionTestStatus)
        }

    @Test
    fun `second invoke while TESTING does not start another attempt`() =
        runTest {
            seedStoredConnection()
            testerPort.nextResult = CacConnectionTestResult.Success(environments = listOf(env("stratum")))
            val persisted = settingsPort.settingsFlow.first()
            val cacState = MutableStateFlow(CacTransientState())
            val editor = delegate.buildCacEditorUiState(persisted, cacState.value, "")

            delegate.onCacTestConnection(this, "test", cacState, MutableStateFlow(""), editor) {}
            val testingEditor = delegate.buildCacEditorUiState(persisted, cacState.value, "")
            assertEquals(CacConnectionTestStatus.TESTING, testingEditor.connectionTestStatus)
            delegate.onCacTestConnection(this, "test", cacState, MutableStateFlow(""), testingEditor) {}
            advanceUntilIdle()

            assertEquals(1, testerPort.requests.size)
        }

    @Test
    fun `editing the url after a failure clears the diagnostic`() =
        runTest {
            val cacState =
                MutableStateFlow(
                    CacTransientState(connectionTestDiagnostic = CacConnectionDiagnosticUi.UNREACHABLE),
                )
            val editor = CacEditorUiState(url = "https://daemon.example.com", passwordPresent = true)

            delegate.onCacUrlChange(cacState, MutableStateFlow(""), editor, "https://daemon.example.com")

            assertEquals(null, cacState.value.connectionTestDiagnostic)
        }

    @Test
    fun `copy names the MCP password and the daemon host where the ticket requires it`() {
        val unauthorized = cacDiagnosticCopy(CacConnectionDiagnostic.UNAUTHORIZED, "daemon.example.com")
        assertTrue(unauthorized.contains("CAC_MCP_PASSWORD"))
        val unreachable = cacDiagnosticCopy(CacConnectionDiagnostic.UNREACHABLE, cacDaemonHost("https://daemon.example.com:8734"))
        assertTrue(unreachable.contains("daemon.example.com"))
        assertEquals("daemon.example.com", cacDaemonHost("https://daemon.example.com/mcp"))
        assertEquals(null, cacDaemonHost("not a url"))
    }
}
