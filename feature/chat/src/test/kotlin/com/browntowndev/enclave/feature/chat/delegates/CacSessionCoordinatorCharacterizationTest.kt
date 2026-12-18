package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentsUseCase
import com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopIdleCacSessionsUseCase
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacConnectionTesterPort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeCacSessionProgressStarterPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.util.SystemClock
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
 * collects, written before converting them to `onEach`/`launchIn`
 * pipelines. The existing suite starts the coordinator with a fixed
 * settings value, so these pins cover what it is silent on: the settings
 * subscription stays live for the coordinator's lifetime — later settings
 * emissions update `isConfigured`/`daemonHost` in place, in both
 * directions, without a restart — and the pre-start uiState defaults.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Tag("characterization")
class CacSessionCoordinatorCharacterizationTest {
    private val lifecyclePort = FakeCacSessionLifecyclePort()
    private val coordinator =
        CacSessionCoordinator(
            observeCacBindingUseCase = ObserveCacBindingUseCase(lifecyclePort),
            startCacSessionUseCase = StartCacSessionUseCase(lifecyclePort),
            stopCacSessionUseCase = StopCacSessionUseCase(lifecyclePort),
            listCacEnvironmentsUseCase = ListCacEnvironmentsUseCase(FakeCacConnectionTesterPort()),
            stopIdleCacSessionsUseCase =
                StopIdleCacSessionsUseCase(
                    lifecyclePort,
                    FakeCacSessionPort(),
                    FakeCacChatBindingStorePort(),
                    FakeSettingsPort(),
                    SystemClock(),
                ),
            startCacProgressPollingUseCase = StartCacProgressPollingUseCase(FakeCacSessionProgressStarterPort()),
            stopCacProgressPollingUseCase = StopCacProgressPollingUseCase(FakeCacSessionProgressStarterPort()),
            errorHandler = FakeViewModelErrorHandler(),
            loggingPort = FakeLoggingPort(),
        )

    private val configuredSettings =
        SettingsData(
            cacConfig =
                CacConfig(
                    daemonUrl = "https://daemon.example.com",
                    defaultEnvironment = "stratum",
                    defaultProject = "cac-live-test",
                ),
            cacPasswordPresent = true,
        )

    @Test
    fun `uiState starts unconfigured with no banner before start`() {
        val state = coordinator.uiState.value
        assertFalse(state.isConfigured)
        assertNull(state.daemonHost)
        assertNull(state.banner)
    }

    @Test
    fun `settings re-emissions update configuration in place in both directions`() =
        runTest {
            val chatIdFlow = MutableStateFlow<String?>(null)
            val settingsFlow = MutableStateFlow(SettingsData())
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            assertFalse(coordinator.uiState.value.isConfigured)
            assertNull(coordinator.uiState.value.daemonHost)

            settingsFlow.value = configuredSettings
            runCurrent()
            assertTrue(coordinator.uiState.value.isConfigured)
            assertEquals("daemon.example.com", coordinator.uiState.value.daemonHost)

            settingsFlow.value = SettingsData()
            runCurrent()
            assertFalse(coordinator.uiState.value.isConfigured)
            assertNull(coordinator.uiState.value.daemonHost)
        }
}
