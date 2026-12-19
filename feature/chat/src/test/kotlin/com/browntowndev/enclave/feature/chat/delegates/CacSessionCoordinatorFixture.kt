package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.inference.DenyProviderAuthPromptPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentsUseCase
import com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopIdleCacSessionsUseCase
import com.browntowndev.enclave.application.usecase.inference.ObserveProviderAuthPromptUseCase
import com.browntowndev.enclave.application.usecase.inference.ResolveProviderAuthPromptUseCase
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacConnectionTesterPort
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeCacSessionProgressStarterPort
import com.browntowndev.enclave.core.testing.FakeGitHubConnectionPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Shared [CacSessionCoordinator] wiring for the coordinator test suites, so
 * every class constructs the coordinator and its configured settings the
 * same way. Follows the `ChatViewModelTestSupport` pattern: one fixture
 * object owns the fakes, the coordinator, and the seed helpers.
 */
class CacSessionCoordinatorFixture {
    val lifecyclePort = FakeCacSessionLifecyclePort()
    val settingsPort = FakeSettingsPort()
    val credentialPort = FakeCacCredentialPort()
    val testerPort = FakeCacConnectionTesterPort()
    val errorHandler = FakeViewModelErrorHandler()
    val bindingStore = FakeCacChatBindingStorePort()
    val starterPort = FakeCacSessionProgressStarterPort()
    val sessionPort = FakeCacSessionPort()
    val gitHubPort = FakeGitHubConnectionPort().apply {
        seededState = GitHubConnectionResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
    }

    val coordinator =
        CacSessionCoordinator(
            observeCacBindingUseCase = ObserveCacBindingUseCase(lifecyclePort),
            startCacSessionUseCase = StartCacSessionUseCase(lifecyclePort),
            stopCacSessionUseCase = StopCacSessionUseCase(lifecyclePort),
            listCacEnvironmentsUseCase = ListCacEnvironmentsUseCase(testerPort),
            getGitHubConnectionUseCase = GetGitHubConnectionUseCase(gitHubPort),
            getGitHubConnectUrlUseCase = GetGitHubConnectUrlUseCase(gitHubPort),
            observeProviderAuthPromptUseCase = ObserveProviderAuthPromptUseCase(DenyProviderAuthPromptPort),
            resolveProviderAuthPromptUseCase = ResolveProviderAuthPromptUseCase(DenyProviderAuthPromptPort),
            stopIdleCacSessionsUseCase =
                StopIdleCacSessionsUseCase(lifecyclePort, sessionPort, bindingStore, settingsPort, SystemClock()),
            startCacProgressPollingUseCase = StartCacProgressPollingUseCase(starterPort),
            stopCacProgressPollingUseCase = StopCacProgressPollingUseCase(starterPort),
            errorHandler = errorHandler,
            loggingPort = FakeLoggingPort(),
        )

    val configuredSettings =
        SettingsData(
            cacConfig =
                CacConfig(
                    daemonUrl = "https://daemon.example.com",
                    defaultEnvironment = "stratum",
                    defaultProject = "cac-live-test",
                ),
            cacPasswordPresent = true,
        )

    val chatIdFlow = MutableStateFlow<String?>("chat-1")
    val settingsFlow = MutableStateFlow(configuredSettings)

    fun binding(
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

    fun env(name: String) = CacEnvironmentInfo(name = name, status = CacEnvironmentStatus.PUBLISHED)

    /** Seeds the use case's own settings/credential fakes so its configure check passes. */
    suspend fun seedTesterConfig() {
        settingsPort.seed(configuredSettings)
        credentialPort.saveCacMcpPassword("stored-secret")
    }
}
