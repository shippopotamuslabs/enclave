package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.repository.SettingsData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * ENC-896 characterization pins for [CacSessionCoordinator], updated for
 * ENC-1032: configuration comes from the effective CAC endpoint, not from
 * stored daemon settings. Later settings emissions still feed default
 * environment/project, and the pre-start uiState defaults stay empty.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Tag("characterization")
class CacSessionCoordinatorCharacterizationTest {
    private val fixture = CacSessionCoordinatorFixture()
    private val coordinator = fixture.coordinator

    @Test
    fun `uiState starts unconfigured with no banner before start`() {
        val state = coordinator.uiState.value
        assertFalse(state.isConfigured)
        assertNull(state.daemonHost)
        assertNull(state.banner)
    }

    @Test
    fun `effective endpoint configures the chooser even with empty stored settings`() =
        runTest {
            val chatIdFlow = MutableStateFlow<String?>(null)
            val settingsFlow = MutableStateFlow(SettingsData())
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            assertTrue(coordinator.uiState.value.isConfigured)
            assertEquals("daemon.example.com", coordinator.uiState.value.daemonHost)

            settingsFlow.value = SettingsData()
            runCurrent()
            assertTrue(coordinator.uiState.value.isConfigured)
            assertEquals("daemon.example.com", coordinator.uiState.value.daemonHost)
        }
}
