package com.browntowndev.enclave.feature.settings

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.TestCacConnectionUseCase
import com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase
import com.browntowndev.enclave.core.testing.FakeCacConnectionTesterPort
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.cac.cacDiagnosticCopy
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.cacDaemonHost
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class CacConfigureViewModelTest {
    private lateinit var settingsFlow: MutableStateFlow<SettingsData>
    private lateinit var preferencesUseCases: FakeSettingsPreferencesUseCases
    private lateinit var cloudSyncPort: FakeCloudSyncPort
    private lateinit var testerPort: FakeCacConnectionTesterPort
    private lateinit var viewModel: CacConfigureViewModel

    @BeforeEach
    fun setup() {
        settingsFlow = MutableStateFlow(SettingsData())
        preferencesUseCases =
            FakeSettingsPreferencesUseCases(
                getSettings = FakeGetSettingsUseCase().apply { flow = settingsFlow },
            )
        cloudSyncPort = FakeCloudSyncPort()
        testerPort = FakeCacConnectionTesterPort()
        val cacDelegate =
            SettingsCacDelegate(
                preferencesUseCases = preferencesUseCases,
                cloudSyncControlUseCase = CloudSyncControlUseCase(cloudSyncPort),
                testCacConnectionUseCase =
                    TestCacConnectionUseCase(
                        FakeSettingsPort(),
                        FakeCacCredentialPort(),
                        testerPort,
                    ),
                errorHandler = FakeViewModelErrorHandler(),
            )
        viewModel = CacConfigureViewModel(preferencesUseCases, cacDelegate, FakeViewModelErrorHandler())
    }

    @Test
    fun `cac editor defaults empty and cannot save`() =
        runTest {
            viewModel.uiState.test {
                val editor = awaitItem()

                assertEquals(CacEditorUiState(), editor)
                assertFalse(editor.canSave)
                assertFalse(editor.hasPassword)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `cac editor reflects persisted config and stored password presence`() =
        runTest {
            viewModel.uiState.test {
                assertEquals(CacEditorUiState(), awaitItem())

                settingsFlow.value =
                    SettingsData(
                        cacConfig =
                            CacConfig(
                                daemonUrl = "https://stored.example.com",
                                defaultEnvironment = "stratum",
                                defaultProject = "cac-live-test",
                            ),
                        cacPasswordPresent = true,
                    )

                val editor = awaitItem()
                assertEquals("https://stored.example.com", editor.url)
                assertEquals("stratum", editor.defaultEnvironment)
                assertEquals("cac-live-test", editor.defaultProject)
                assertEquals("", editor.currentPassword)
                assertTrue(editor.passwordPresent)
                assertTrue(editor.canSave)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `cac editor save enablement follows entered url and password`() =
        runTest {
            viewModel.uiState.test {
                assertEquals(CacEditorUiState(), awaitItem())

                viewModel.onCacUrlChange("https://daemon.example.com")
                assertFalse(awaitItem().canSave)

                viewModel.onCacPasswordChange("secret")
                val editor = awaitItem()
                assertEquals("secret", editor.currentPassword)
                assertTrue(editor.canSave)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `cac connection test success is invalidated by url or password changes`() =
        runTest {
            viewModel.uiState.test {
                assertEquals(CacEditorUiState(), awaitItem())

                viewModel.onCacUrlChange("https://daemon.example.com")
                awaitItem()
                viewModel.onCacPasswordChange("secret")
                awaitItem()
                viewModel.onCacConnectionTestSucceeded(listOf("stratum", "default"))

                var editor = awaitItem()
                assertEquals(CacConnectionTestStatus.SUCCESS, editor.connectionTestStatus)
                assertNotNull(editor.connectionTestFingerprint)
                assertEquals(listOf("stratum", "default"), editor.environments)

                // Re-entering the same value keeps the successful result.
                viewModel.onCacUrlChange("https://daemon.example.com")
                expectNoEvents()

                viewModel.onCacUrlChange("https://other.example.com")
                advanceUntilIdle()
                editor = expectMostRecentItem()
                assertEquals(CacConnectionTestStatus.IDLE, editor.connectionTestStatus)
                assertNull(editor.connectionTestFingerprint)

                viewModel.onCacConnectionTestSucceeded(listOf("stratum"))
                assertEquals(CacConnectionTestStatus.SUCCESS, awaitItem().connectionTestStatus)

                viewModel.onCacPasswordChange("different")
                advanceUntilIdle()
                editor = expectMostRecentItem()
                assertEquals("different", editor.currentPassword)
                assertEquals(CacConnectionTestStatus.IDLE, editor.connectionTestStatus)
                assertNull(editor.connectionTestFingerprint)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `onTestCacConnection emits snackbar and diagnostic on failure`() =
        runTest {
            testerPort.nextResult = CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNREACHABLE)

            viewModel.uiState.test {
                assertEquals(CacEditorUiState(), awaitItem())

                viewModel.onCacUrlChange("https://daemon.example.com")
                awaitItem()
                viewModel.onCacPasswordChange("secret")
                awaitItem()

                viewModel.snackbarMessages.test {
                    viewModel.onTestCacConnection()
                    advanceUntilIdle()

                    assertEquals(
                        cacDiagnosticCopy(
                            CacConnectionDiagnostic.UNREACHABLE,
                            cacDaemonHost("https://daemon.example.com"),
                        ),
                        awaitItem(),
                    )
                    cancelAndIgnoreRemainingEvents()
                }

                val testingState = awaitItem()
                assertEquals(CacConnectionTestStatus.TESTING, testingState.connectionTestStatus)

                val failedState = awaitItem()
                assertEquals(CacConnectionTestStatus.IDLE, failedState.connectionTestStatus)
                assertEquals(CacConnectionDiagnosticUi.UNREACHABLE, failedState.connectionTestDiagnostic)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `onSaveCacSettings saves trimmed config and entered password`() =
        runTest {
            viewModel.uiState.test {
                assertEquals(CacEditorUiState(), awaitItem())

                viewModel.onCacUrlChange("  https://daemon.example.com  ")
                awaitItem()
                viewModel.onCacDefaultEnvironmentChange(" stratum ")
                awaitItem()
                viewModel.onCacProjectChange(" cac-live-test ")
                awaitItem()
                viewModel.onCacPasswordChange("secret")
                awaitItem()

                var succeeded = false
                viewModel.onSaveCacSettings(onSuccess = { succeeded = true })
                advanceUntilIdle()

                assertEquals(
                    listOf(
                        CacConfig(
                            daemonUrl = "https://daemon.example.com",
                            defaultEnvironment = "stratum",
                            defaultProject = "cac-live-test",
                        ),
                    ),
                    preferencesUseCases.saveCacConfig.calls,
                )
                assertEquals(listOf("secret"), preferencesUseCases.saveCacMcpPassword.calls)
                assertEquals(1, cloudSyncPort.count("triggerSync"))
                assertEquals("", awaitItem().currentPassword)
                assertTrue(succeeded)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `onSaveCacSettings reads latest persisted config when uiState is unsubscribed`() =
        runTest {
            settingsFlow.value =
                SettingsData(
                    cacConfig =
                        CacConfig(
                            daemonUrl = "https://fresh-cac.example.com",
                            defaultEnvironment = "stratum",
                            defaultProject = "enclave",
                        ),
                    cacPasswordPresent = true,
                )

            var succeeded = false
            viewModel.onSaveCacSettings(onSuccess = { succeeded = true })
            advanceUntilIdle()

            assertTrue(succeeded)
            assertEquals(
                listOf(
                    CacConfig(
                        daemonUrl = "https://fresh-cac.example.com",
                        defaultEnvironment = "stratum",
                        defaultProject = "enclave",
                    ),
                ),
                preferencesUseCases.saveCacConfig.calls,
            )
        }

    @Test
    fun `onClearCacMcpPassword clears entered password and stored credential`() =
        runTest {
            viewModel.uiState.test {
                assertEquals(CacEditorUiState(), awaitItem())

                viewModel.onCacPasswordChange("secret")
                assertEquals("secret", awaitItem().currentPassword)

                viewModel.onClearCacMcpPassword()
                advanceUntilIdle()

                assertEquals(1, preferencesUseCases.clearCacMcpPassword.callCount)
                assertEquals("", awaitItem().currentPassword)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `onRemoveCacSettings clears editor state and stored credentials`() =
        runTest {
            viewModel.uiState.test {
                assertEquals(CacEditorUiState(), awaitItem())

                viewModel.onCacUrlChange("https://daemon.example.com")
                awaitItem()
                viewModel.onCacPasswordChange("secret")
                awaitItem()
                viewModel.onCacDefaultEnvironmentChange("stratum")
                awaitItem()
                viewModel.onCacConnectionTestSucceeded(listOf("stratum"))
                awaitItem()

                var succeeded = false
                viewModel.onRemoveCacSettings(onSuccess = { succeeded = true })
                advanceUntilIdle()

                assertEquals(1, preferencesUseCases.clearCacMcpPassword.callCount)
                assertEquals(1, preferencesUseCases.clearCacConfig.callCount)
                assertEquals(1, cloudSyncPort.count("triggerSync"))
                assertEquals(CacEditorUiState(), awaitItem())
                assertTrue(succeeded)
                cancelAndIgnoreRemainingEvents()
            }
        }
}
