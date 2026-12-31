package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.testing.MainViewModelTestFixture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

/**
 * ENC-895 characterization pins for [MainViewModel]'s manual auth-state
 * collect, written before converting it to a derived pipeline. Pins:
 * startup reaches Ready carrying the initialized models result, and a
 * later auth emission updates only the auth slice of the existing Ready
 * state (models result and vault-lock state are preserved, and a cached
 * DEK is never re-locked by an auth re-emission).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Tag("characterization")
class MainViewModelFlowCharacterizationTest {
    private val testDispatcher = StandardTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private val fixture = MainViewModelTestFixture()

    private val initializedModelsResult =
        DownloadModelsResult(
            allModels = emptyMap(),
            modelsToDownload = emptyList(),
            scanResult =
                ModelScanResult(
                    missingModels = emptyList(),
                    partialDownloads = emptyMap(),
                    allValid = true,
                ),
        )

    @BeforeEach
    fun setUp() {
        fixture.fakeInitializeModelsUseCase.result = initializedModelsResult
        // Unlocked vault (cached DEK): startup initializes models and the
        // auth collector must never re-lock on re-emission.
        fixture.cryptoManager.isDeviceKeyAvailableValue = true
        runBlocking {
            fixture.settingsPort.updateOnboardingCompleted(true)
        }
    }

    @Test
    fun `startup reaches Ready with the initialized models result and unauthenticated auth state`() =
        runTest(testDispatcher) {
            val viewModel = fixture.createViewModel()
            advanceUntilIdle()

            val state = viewModel.startupState.value as AppStartupState.Ready
            assertEquals(initializedModelsResult, state.modelsResult)
            assertEquals(VaultAuthUiState.Unauthenticated, state.authState)
            assertFalse(state.isVaultLocked)
            assertTrue(state.onboardingCompleted)
        }

    @Test
    fun `auth re-emission updates only the auth slice and preserves models result and unlock`() =
        runTest(testDispatcher) {
            val viewModel = fixture.createViewModel()
            advanceUntilIdle()

            fixture.authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-1", "User One", "one@example.com", null)),
            )
            advanceUntilIdle()

            val state = viewModel.startupState.value as AppStartupState.Ready
            val auth = state.authState as VaultAuthUiState.Authenticated
            assertEquals("uid-1", auth.user.uid)
            assertEquals(initializedModelsResult, state.modelsResult)
            assertFalse(state.isVaultLocked)

            // Signing back out flips the auth slice again; the rest is untouched.
            fixture.authManager.setAuthState(AuthState.Unauthenticated)
            advanceUntilIdle()

            val signedOut = viewModel.startupState.value as AppStartupState.Ready
            assertEquals(VaultAuthUiState.Unauthenticated, signedOut.authState)
            assertEquals(initializedModelsResult, signedOut.modelsResult)
            assertFalse(signedOut.isVaultLocked)
        }
}
