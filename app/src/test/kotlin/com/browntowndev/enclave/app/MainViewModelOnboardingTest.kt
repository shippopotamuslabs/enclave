package com.browntowndev.enclave.app

import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.presentation.AppStartupState
import com.browntowndev.enclave.testing.MainViewModelTestFixture
import com.browntowndev.enclave.testing.emptyModelsResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelOnboardingTest {
    private val testDispatcher = StandardTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    // --------------- OB-01 ---------------

    @Test
    @DisplayName("OB-01 — First-launch routes to onboarding when onboardingCompleted = false")
    fun `OB-01 when onboardingCompleted is false initialRoute equals onboarding`() =
        runTest(testDispatcher) {
            // Given: FakeSettingsPort that emits SettingsData(onboardingCompleted = false)
            // The default FakeSettingsPort already emits onboardingCompleted = false
            val fixture = MainViewModelTestFixture()
            fixture.fakeInitializeModelsUseCase.result = emptyModelsResult()
            fixture.cryptoManager.isDeviceKeyAvailableValue = true

            // When: MainViewModel is constructed with onboardingCompleted = false
            val viewModel = fixture.createViewModel()

            advanceUntilIdle()

            // Then: startupState is Ready and initialRoute is "onboarding"
            val state = viewModel.startupState.value
            assertTrue(state is AppStartupState.Ready, "startupState should be Ready but was $state")
            val readyState = state as AppStartupState.Ready
            assertEquals(
                "onboarding",
                readyState.initialRoute,
                "initialRoute should be 'onboarding' when settingsRepository reports onboardingCompleted = false",
            )
        }
}
