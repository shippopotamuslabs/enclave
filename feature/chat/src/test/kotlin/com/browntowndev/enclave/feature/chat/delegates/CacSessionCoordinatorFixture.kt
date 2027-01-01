package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.cac.GitHubConnectionPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.BindCacEnvironmentRepoUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchCacSessionStateUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchCacWorkingDiffUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatWorkingDiffUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchSessionLinkedPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase
import com.browntowndev.enclave.application.usecase.cac.GetCacSessionDockUseCase
import com.browntowndev.enclave.application.usecase.cac.GetCacSessionStateUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentsUseCase
import com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopIdleCacSessionsUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacEnvironmentManagementPort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeCacSessionProgressStarterPort
import com.browntowndev.enclave.core.testing.FakeCacWorkingDiffPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeGitHubPrPort
import com.browntowndev.enclave.core.testing.FakeGitHubConnectionPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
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
    val errorHandler = FakeViewModelErrorHandler()
    val bindingStore = FakeCacChatBindingStorePort()
    val starterPort = FakeCacSessionProgressStarterPort()
    val sessionPort = FakeCacSessionPort()
    val environmentPort = FakeCacEnvironmentManagementPort()
    val gitHubPort = FakeGitHubConnectionPort().apply {
        seededState = GitHubConnectionResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
    }
    val entitlementPort = FakeEntitlementPort(EntitlementState.Entitled())
    val telemetry = FakeTelemetry()
    val workingDiffPort = FakeCacWorkingDiffPort()
    val pullRequestPort = FakeGitHubPrPort()
    val activeChatIdOwner = FakeActiveChatIdOwner()

    class FakeActiveChatIdOwner : ActiveChatIdOwner {
        var ensureHandler: suspend () -> com.browntowndev.enclave.domain.model.chat.ChatId = {
            error("ensurePersistedChatId not configured")
        }
        val adoptedChatIds = mutableListOf<com.browntowndev.enclave.domain.model.chat.ChatId>()

        override fun adoptChatId(chatId: com.browntowndev.enclave.domain.model.chat.ChatId) {
            adoptedChatIds += chatId
        }

        override suspend fun ensurePersistedChatId(): com.browntowndev.enclave.domain.model.chat.ChatId = ensureHandler()
    }

    fun coordinatorWithGitHubPort(port: GitHubConnectionPort): CacSessionCoordinator =
        CacSessionCoordinator(
            observeCacBindingUseCase = ObserveCacBindingUseCase(lifecyclePort),
            startCacSessionUseCase = StartCacSessionUseCase(lifecyclePort, entitlementPort),
            stopCacSessionUseCase = StopCacSessionUseCase(lifecyclePort),
            listCacEnvironmentsUseCase = ListCacEnvironmentsUseCase(sessionPort),
            getGitHubConnectionUseCase = GetGitHubConnectionUseCase(port),
            getCacEnvironmentForApprovalUseCase = GetCacEnvironmentForApprovalUseCase(environmentPort),
            getGitHubConnectUrlUseCase = GetGitHubConnectUrlUseCase(port),
            bindCacEnvironmentRepoUseCase = BindCacEnvironmentRepoUseCase(environmentPort),
            stopIdleCacSessionsUseCase =
                StopIdleCacSessionsUseCase(lifecyclePort, sessionPort, bindingStore, settingsPort, SystemClock()),
            startCacProgressPollingUseCase = StartCacProgressPollingUseCase(starterPort),
            stopCacProgressPollingUseCase = StopCacProgressPollingUseCase(starterPort),
            // Dock lookups resolve through the lifecycle port's own store:
            // fixture bindings are seeded there via lifecyclePort.seed.
            getCacSessionDockUseCase =
                GetCacSessionDockUseCase(
                    GetCacSessionStateUseCase(
                        lifecyclePort.bindingStore,
                        FetchCacSessionStateUseCase(sessionPort),
                    ),
                    FetchChatSessionPullRequestsUseCase(
                        lifecyclePort.bindingStore,
                        FetchSessionLinkedPullRequestsUseCase(pullRequestPort),
                    ),
                    FetchChatWorkingDiffUseCase(
                        lifecyclePort.bindingStore,
                        FetchCacWorkingDiffUseCase(workingDiffPort),
                        entitlementPort,
                    ),
                ),
            observeEntitlementStateUseCase = ObserveEntitlementStateUseCase(entitlementPort),
            activeChatIdOwner = activeChatIdOwner,
            errorHandler = errorHandler,
            telemetry = telemetry,
        )

    val coordinator: CacSessionCoordinator = coordinatorWithGitHubPort(gitHubPort)

    val configuredSettings =
        SettingsData(
            cacConfig =
                CacConfig(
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

    fun env(
        name: String,
        repoSlug: String = "",
        status: CacEnvironmentStatus = CacEnvironmentStatus.PUBLISHED,
        version: Int = 0,
        checkpointRef: String? = null,
    ) =
        CacEnvironmentInfo(
            name = name,
            status = status,
            version = version,
            repoSlug = repoSlug,
            checkpointRef = checkpointRef,
        )
}
