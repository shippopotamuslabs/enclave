package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class SettingsCacDelegateTest {
    private val preferencesUseCases = FakeSettingsPreferencesUseCases()
    private val cloudSyncPort = FakeCloudSyncPort()
    private val errorHandler = FakeViewModelErrorHandler()
    private val delegate =
        SettingsCacDelegate(
            preferencesUseCases = preferencesUseCases,
            cloudSyncControlUseCase = CloudSyncControlUseCase(cloudSyncPort),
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
}
