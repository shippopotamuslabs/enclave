package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.feature.chat.CacAccessUi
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
 * ENC-896 characterization pins for [CacSessionCoordinator]'s manual
 * collects, updated for ENC-1032: entitlement, not a stored daemon URL,
 * drives `isConfigured`. Later entitlement emissions update access in
 * place, in both directions, without a restart.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Tag("characterization")
class CacSessionCoordinatorCharacterizationTest {
    private val fixture = CacSessionCoordinatorFixture()
    private val coordinator = fixture.coordinator

    @Test
    fun `uiState starts hidden with no banner before start`() {
        val state = coordinator.uiState.value
        assertFalse(state.isConfigured)
        assertEquals(CacAccessUi.Hidden, state.access)
        assertNull(state.daemonHost)
        assertNull(state.banner)
    }

    @Test
    fun `entitlement re-emissions update CAC access in place in both directions`() =
        runTest {
            val chatIdFlow = MutableStateFlow<String?>(null)
            coordinator.start(backgroundScope, chatIdFlow, fixture.settingsFlow)
            runCurrent()
            assertTrue(coordinator.uiState.value.isConfigured)
            assertEquals(CacAccessUi.Live, coordinator.uiState.value.access)

            fixture.entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            runCurrent()
            assertFalse(coordinator.uiState.value.isConfigured)
            assertEquals(CacAccessUi.Hidden, coordinator.uiState.value.access)

            fixture.entitlementPort.setEntitlementState(EntitlementState.Entitled())
            runCurrent()
            assertTrue(coordinator.uiState.value.isConfigured)
            assertEquals(CacAccessUi.Live, coordinator.uiState.value.access)
        }
}
