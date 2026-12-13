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
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeCacSessionProgressStarterPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacSessionCoordinatorTest {
    private val lifecyclePort = FakeCacSessionLifecyclePort()
    private val settingsPort = FakeSettingsPort()
    private val credentialPort = FakeCacCredentialPort()
    private val testerPort = FakeCacConnectionTesterPort()
    private val errorHandler = FakeViewModelErrorHandler()
    private val bindingStore = FakeCacChatBindingStorePort()
    private val starterPort = FakeCacSessionProgressStarterPort()
    private val sessionPort = FakeCacSessionPort()
    private val coordinator =
        CacSessionCoordinator(
            observeCacBindingUseCase = ObserveCacBindingUseCase(lifecyclePort),
            startCacSessionUseCase = StartCacSessionUseCase(lifecyclePort),
            stopCacSessionUseCase = StopCacSessionUseCase(lifecyclePort),
            listCacEnvironmentsUseCase = ListCacEnvironmentsUseCase(testerPort),
            stopIdleCacSessionsUseCase =
                StopIdleCacSessionsUseCase(lifecyclePort, sessionPort, bindingStore, settingsPort, SystemClock()),
            startCacProgressPollingUseCase = StartCacProgressPollingUseCase(starterPort),
            stopCacProgressPollingUseCase = StopCacProgressPollingUseCase(starterPort),
            errorHandler = errorHandler,
            loggingPort = FakeLoggingPort(),
        )

    private val chatIdFlow = MutableStateFlow<String?>("chat-1")
    private val settingsFlow =
        MutableStateFlow(
            SettingsData(
                cacConfig =
                    CacConfig(
                        daemonUrl = "https://daemon.example.com",
                        defaultEnvironment = "stratum",
                        defaultProject = "cac-live-test",
                    ),
                cacPasswordPresent = true,
            ),
        )

    private fun binding(
        chatId: String = "chat-1",
        status: CacSessionStatus = CacSessionStatus.RUNNING,
    ) = CacChatBinding(
        chatId = chatId,
        sessionId = "session-1",
        daemonUrl = "https://daemon.example.com/mcp",
        environment = "stratum",
        project = "cac-live-test",
        status = status,
    )

    private fun env(name: String) = CacEnvironmentInfo(name = name, status = CacEnvironmentStatus.PUBLISHED)

    /** Seeds the use case's own settings/credential fakes so its configure check passes. */
    private suspend fun seedTesterConfig() {
        settingsPort.seed(
            SettingsData(
                cacConfig =
                    CacConfig(
                        daemonUrl = "https://daemon.example.com",
                        defaultEnvironment = "stratum",
                        defaultProject = "cac-live-test",
                    ),
                cacPasswordPresent = true,
            ),
        )
        credentialPort.saveCacMcpPassword("stored-secret")
    }

    @Test
    fun `unconfigured settings surface no chip state and no banner`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, MutableStateFlow(SettingsData()))
            runCurrent()

            val state = coordinator.uiState.value
            assertEquals(false, state.isConfigured)
            assertEquals(null, state.banner)
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
            assertTrue(testerPort.requests.isEmpty())
        }

    @Test
    fun `configured settings expose the daemon host`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            val state = coordinator.uiState.value
            assertEquals(true, state.isConfigured)
            assertEquals("daemon.example.com", state.daemonHost)
            assertEquals(null, state.banner)
        }

    @Test
    fun `provisioning and running bindings map to starting and running banners`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding(status = CacSessionStatus.PROVISIONING))
            runCurrent()
            assertEquals(
                CacSessionPhaseUi.STARTING,
                coordinator.uiState.value.banner
                    ?.phase,
            )

            lifecyclePort.seed(binding(status = CacSessionStatus.RUNNING))
            runCurrent()
            val banner = coordinator.uiState.value.banner
            assertEquals(CacSessionPhaseUi.RUNNING, banner?.phase)
            assertEquals("stratum", banner?.environment)
            assertEquals("cac-live-test", banner?.project)
        }

    @Test
    fun `done stays visible as complete after the binding lands STOPPED until dismissed`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding(status = CacSessionStatus.DONE))
            runCurrent()
            assertEquals(
                CacSessionPhaseUi.COMPLETE,
                coordinator.uiState.value.banner
                    ?.phase,
            )

            lifecyclePort.seed(binding(status = CacSessionStatus.STOPPED))
            runCurrent()
            assertEquals(
                CacSessionPhaseUi.COMPLETE,
                coordinator.uiState.value.banner
                    ?.phase,
            )

            coordinator.dismissBanner()
            assertEquals(null, coordinator.uiState.value.banner)
        }

    @Test
    fun `stopping a running session records the stop and lands the stopped phase`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()

            coordinator.stopSession(backgroundScope)
            runCurrent()

            assertTrue(lifecyclePort.calls.contains("stop:chat-1"))
            assertEquals(
                CacSessionPhaseUi.STOPPED,
                coordinator.uiState.value.banner
                    ?.phase,
            )
        }

    @Test
    fun `switching chats clears the banner`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            assertEquals(
                CacSessionPhaseUi.RUNNING,
                coordinator.uiState.value.banner
                    ?.phase,
            )

            chatIdFlow.value = "chat-2"
            runCurrent()
            assertEquals(null, coordinator.uiState.value.banner)
        }

    @Test
    fun `chooser loads daemon environments and preselects the saved default`() =
        runTest {
            seedTesterConfig()
            testerPort.nextResult =
                CacConnectionTestResult.Success(
                    environments = listOf(env("stratum"), env("cac-live-test"), env("default")),
                )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            coordinator.openChooser(backgroundScope)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals(listOf("stratum", "cac-live-test", "default"), chooser?.environments)
            assertEquals("stratum", chooser?.selectedEnvironment)
            assertEquals("cac-live-test", chooser?.project)
            assertEquals(false, chooser?.isLoadingEnvironments)
        }

    @Test
    fun `chooser falls back to the saved default when the daemon is unreachable`() =
        runTest {
            seedTesterConfig()
            testerPort.nextResult = CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNREACHABLE)
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            coordinator.openChooser(backgroundScope)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals(listOf("stratum"), chooser?.environments)
            assertEquals("stratum", chooser?.selectedEnvironment)
            assertEquals(true, chooser?.envLoadFailed)
        }

    @Test
    fun `confirming start creates the binding and the banner follows`() =
        runTest {
            seedTesterConfig()
            testerPort.nextResult =
                CacConnectionTestResult.Success(environments = listOf(env("stratum"), env("default")))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.onEnvironmentSelected("default")

            coordinator.requestStart()
            val confirm = coordinator.uiState.value.pendingStartConfirm
            assertEquals("daemon.example.com", confirm?.host)
            assertEquals("default", confirm?.environment)
            assertEquals("cac-live-test", confirm?.project)
            assertEquals(null, coordinator.uiState.value.chooser)

            coordinator.confirmStart(backgroundScope)
            runCurrent()
            assertTrue(lifecyclePort.calls.contains("createAndBind:chat-1"))
            assertEquals(
                CacSessionPhaseUi.RUNNING,
                coordinator.uiState.value.banner
                    ?.phase,
            )
        }

    @Test
    fun `start failure surfaces the typed copy through the error handler`() =
        runTest {
            seedTesterConfig()
            testerPort.nextResult = CacConnectionTestResult.Success(environments = listOf(env("stratum")))
            lifecyclePort.createAndBindFailure = CacRemoteException.Unauthorized
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.requestStart()

            coordinator.confirmStart(backgroundScope)
            runCurrent()

            assertEquals(null, coordinator.uiState.value.pendingStartConfirm)
            assertTrue(errorHandler.handledUserMessages.any { it.contains("CAC_MCP_PASSWORD") })
        }

    @Test
    fun `pending stop binding shows a stopped banner and blocks the chooser`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding().copy(pendingStop = true))
            runCurrent()

            assertEquals(
                CacSessionPhaseUi.STOPPED,
                coordinator.uiState.value.banner
                    ?.phase,
            )
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
        }

    @Test
    fun `dismissed complete banner stays dismissed across re-emission and stop recording`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding(status = CacSessionStatus.DONE))
            runCurrent()
            assertEquals(
                CacSessionPhaseUi.COMPLETE,
                coordinator.uiState.value.banner
                    ?.phase,
            )

            coordinator.dismissBanner()
            assertEquals(null, coordinator.uiState.value.banner)

            lifecyclePort.seed(binding(status = CacSessionStatus.DONE))
            runCurrent()
            assertEquals(null, coordinator.uiState.value.banner)

            lifecyclePort.seed(binding(status = CacSessionStatus.STOPPED))
            runCurrent()
            assertEquals(null, coordinator.uiState.value.banner)
        }

    @Test
    fun `unknown daemon status shows the unknown banner instead of running`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding(status = CacSessionStatus.UNKNOWN))
            runCurrent()

            assertEquals(
                CacSessionPhaseUi.UNKNOWN,
                coordinator.uiState.value.banner
                    ?.phase,
            )
        }

    @Test
    fun `confirm with an unparseable daemon host is blocked`() =
        runTest {
            testerPort.nextResult = CacConnectionTestResult.Success(environments = listOf(env("stratum")))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            settingsFlow.value =
                SettingsData(
                    cacConfig = CacConfig(daemonUrl = "daemon.example.com", defaultEnvironment = "stratum"),
                    cacPasswordPresent = true,
                )
            runCurrent()
            assertEquals(null, coordinator.uiState.value.daemonHost)

            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.requestStart()

            assertEquals(null, coordinator.uiState.value.pendingStartConfirm)
            assertTrue(errorHandler.handledUserMessages.any { it.contains("daemon URL") })
        }

    @Test
    fun `start in flight blocks a second chooser open until creation settles`() =
        runTest {
            testerPort.nextResult = CacConnectionTestResult.Success(environments = listOf(env("stratum")))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.requestStart()

            coordinator.confirmStart(backgroundScope)
            assertEquals(true, coordinator.uiState.value.isStarting)
            coordinator.openChooser(backgroundScope)
            runCurrent()

            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals(false, coordinator.uiState.value.isStarting)
            assertEquals(1, lifecyclePort.calls.count { it.startsWith("createAndBind:") })
        }

    @Test
    fun `chooser cannot open for an unpersisted chat`() =
        runTest {
            chatIdFlow.value = null
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            coordinator.openChooser(backgroundScope)
            runCurrent()

            assertEquals(null, coordinator.uiState.value.chooser)
            assertTrue(testerPort.requests.isEmpty())
        }

    @Test
    fun `opening a chat runs the idle check for its bound session`() =
        runTest {
            settingsPort.seed(
                SettingsData(
                    cacConfig =
                        CacConfig(daemonUrl = "https://daemon.example.com", idleStopThresholdMinutes = 30),
                ),
            )
            bindingStore.upsert(binding())
            sessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.IDLE,
                    lastActivityAt =
                        java.time.Instant
                            .now()
                            .minus(2, java.time.temporal.ChronoUnit.HOURS)
                            .toString(),
                ),
            )

            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            runCurrent()

            assertTrue(lifecyclePort.calls.contains("stop:chat-1"))
        }

    @Test
    fun `polling starts when the binding activates and stops when it ends`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            assertTrue(starterPort.starts.isEmpty())

            lifecyclePort.seed(binding(status = CacSessionStatus.RUNNING))
            runCurrent()
            assertEquals(listOf("chat-1"), starterPort.starts)

            lifecyclePort.seed(binding(status = CacSessionStatus.STOPPED))
            runCurrent()
            assertEquals(listOf("chat-1"), starterPort.stops)
        }
}
