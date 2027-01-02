package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.cac.GitHubConnectionPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.EntitlementStateKind
import com.browntowndev.enclave.domain.model.telemetry.GateBlockReason
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacChangeRowUi
import com.browntowndev.enclave.feature.chat.CacChangesSheetUiState
import com.browntowndev.enclave.feature.chat.CacDockChangesUi
import com.browntowndev.enclave.feature.chat.CacDockPullRequestsUi
import com.browntowndev.enclave.feature.chat.CacDockStepsUi
import com.browntowndev.enclave.feature.chat.CacPrSheetUiState
import com.browntowndev.enclave.feature.chat.CacPrStateKindUi
import com.browntowndev.enclave.feature.chat.CacPrTabUi
import com.browntowndev.enclave.feature.chat.CacStepKindUi
import com.browntowndev.enclave.feature.chat.CacStepRowUi
import com.browntowndev.enclave.feature.chat.CacStepsSheetUiState
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestRef
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.filteredByChooserQuery
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.core.ui.cac.GITHUB_CONNECT_FAILED_COPY
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacSessionCoordinatorTest {
    private val fixture = CacSessionCoordinatorFixture()
    private val lifecyclePort = fixture.lifecyclePort
    private val errorHandler = fixture.errorHandler
    private val starterPort = fixture.starterPort
    private val sessionPort = fixture.sessionPort
    private val environmentPort = fixture.environmentPort
    private val gitHubPort get() = fixture.gitHubPort
    private val telemetry get() = fixture.telemetry
    private val coordinator = fixture.coordinator

    private val chatIdFlow = fixture.chatIdFlow
    private val settingsFlow = fixture.settingsFlow

    private fun binding(
        chatId: String = "chat-1",
        status: CacSessionStatus = CacSessionStatus.RUNNING,
        sessionId: String = "session-1",
    ) = fixture.binding(chatId = chatId, status = status, sessionId = sessionId)

    private fun env(
        name: String,
        repoSlug: String = "",
        status: CacEnvironmentStatus = CacEnvironmentStatus.PUBLISHED,
        version: Int = 0,
        checkpointRef: String? = null,
    ) =
        fixture.env(
            name = name,
            repoSlug = repoSlug,
            status = status,
            version = version,
            checkpointRef = checkpointRef,
        )

    @Test
    fun `signed-out entitlement hides the CAC surface`() =
        runTest {
            fixture.entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            coordinator.start(backgroundScope, chatIdFlow, MutableStateFlow(SettingsData()))
            runCurrent()

            val state = coordinator.uiState.value
            assertEquals(false, state.isConfigured)
            assertEquals(CacAccessUi.Hidden, state.access)
            assertEquals(null, state.banner)
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
            assertTrue(sessionPort.toolCalls.none { it == "listEnvironments" })
        }

    @Test
    fun `signing out hides an active session banner`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding(status = CacSessionStatus.RUNNING))
            runCurrent()
            assertEquals(CacSessionPhaseUi.RUNNING, coordinator.uiState.value.banner?.phase)

            fixture.entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            runCurrent()

            assertEquals(CacAccessUi.Hidden, coordinator.uiState.value.access)
            assertEquals(null, coordinator.uiState.value.banner)
        }

    @Test
    fun `entitled signed-in users get a live CAC surface`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            val state = coordinator.uiState.value
            assertEquals(true, state.isConfigured)
            assertEquals(CacAccessUi.Live, state.access)
            assertEquals(null, state.banner)
        }

    @Test
    fun `unentitled signed-in users hit the paywall instead of the chooser`() =
        runTest {
            fixture.entitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            assertEquals(CacAccessUi.Paywall, coordinator.uiState.value.access)
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(true, coordinator.uiState.value.pendingPaywall)
            assertEquals(null, coordinator.uiState.value.chooser)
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
    fun `stopping transitions saving to saved with branch and date`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            lifecyclePort.stopGate = gate
            lifecyclePort.stopResult =
                com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult(
                    checkpointId = "chk-1",
                    expiresAt = "2027-02-01T00:00:00Z",
                )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            coordinator.shared.lastDerivedBanner =
                coordinator.shared.lastDerivedBanner?.copy(branch = "feat/checkpoints")
            coordinator._uiState.update {
                it.copy(banner = it.banner?.copy(branch = "feat/checkpoints"))
            }

            coordinator.stopSession(backgroundScope)
            runCurrent()

            assertEquals(
                com.browntowndev.enclave.feature.chat.CacDockStopStateUi.Saving,
                coordinator.uiState.value.banner?.stopState,
            )
            assertEquals(
                CacSessionPhaseUi.RUNNING,
                coordinator.uiState.value.banner?.phase,
            )

            gate.complete(Unit)
            runCurrent()

            val banner = coordinator.uiState.value.banner
            assertEquals(CacSessionPhaseUi.STOPPED, banner?.phase)
            val saved = banner?.stopState as com.browntowndev.enclave.feature.chat.CacDockStopStateUi.Saved
            assertEquals("feat/checkpoints", saved.branch)
            assertTrue(saved.dateLabel.isNotBlank())

            coordinator.dismissBanner()
            assertEquals(null, coordinator.uiState.value.banner)
        }

    @Test
    fun `stopping failure leaves phase RUNNING and allows retry`() =
        runTest {
            lifecyclePort.stopFailure = CacRemoteException.DaemonError("checkpoint_capture_failed")
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()

            coordinator.stopSession(backgroundScope)
            runCurrent()

            assertEquals(
                CacSessionPhaseUi.RUNNING,
                coordinator.uiState.value.banner?.phase,
            )
            assertEquals(
                com.browntowndev.enclave.feature.chat.CacDockStopStateUi.Failed,
                coordinator.uiState.value.banner?.stopState,
            )
            // ENC-1492: the typed failure is recorded once through the
            // error handler (handleChatFailure), not only logged.
            val stopFailures =
                errorHandler.handledRequests.filter { it.operationName == "chat.cac.session.stop" }
            assertEquals(1, stopFailures.size)
            assertTrue(stopFailures.single().cause is CacRemoteException.DaemonError)
            assertEquals(FailureClassification.EXPECTED, stopFailures.single().classification)

            lifecyclePort.stopFailure = null
            lifecyclePort.stopResult =
                com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult(
                    checkpointId = "chk-retry",
                    expiresAt = "2027-02-01T00:00:00Z",
                )
            coordinator.stopSession(backgroundScope)
            runCurrent()

            assertEquals(
                CacSessionPhaseUi.STOPPED,
                coordinator.uiState.value.banner?.phase,
            )
            assertTrue(
                coordinator.uiState.value.banner?.stopState
                    is com.browntowndev.enclave.feature.chat.CacDockStopStateUi.Saved,
            )
        }

    @Test
    fun `cancelled stop unwinding after replacement stop keeps Saving and live job`() =
        runTest {
            val firstGate = CompletableDeferred<Unit>()
            val secondGate = CompletableDeferred<Unit>()
            lifecyclePort.stopGate = firstGate
            lifecyclePort.stopResult =
                com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult(
                    checkpointId = "chk-2",
                    expiresAt = "2027-02-01T00:00:00Z",
                )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()

            coordinator.stopSession(backgroundScope)
            runCurrent()
            assertEquals(
                com.browntowndev.enclave.feature.chat.CacDockStopStateUi.Saving,
                coordinator.uiState.value.banner?.stopState,
            )

            // ENC-1492 chat-switch race, interleaved manually because the
            // virtual scheduler delivers cancellation immediately while a
            // real daemon call blocks on IO: cancel the in-flight stop,
            // publish the replacement session, and start its stop before
            // the cancelled job gets to unwind.
            coordinator.shared.stopJob?.cancel()
            lifecyclePort.stopGate = secondGate
            val replacement = binding(sessionId = "session-2")
            lifecyclePort.seed(replacement)
            coordinator.publishBanner(replacement)
            coordinator.stopSession(backgroundScope)
            val replacementJob = coordinator.shared.stopJob
            runCurrent()

            assertEquals(
                com.browntowndev.enclave.feature.chat.CacDockStopStateUi.Saving,
                coordinator.uiState.value.banner?.stopState,
            )
            assertTrue(coordinator.shared.stopJob === replacementJob)
            assertTrue(replacementJob?.isActive == true)

            secondGate.complete(Unit)
            runCurrent()

            assertTrue(
                coordinator.uiState.value.banner?.stopState
                    is com.browntowndev.enclave.feature.chat.CacDockStopStateUi.Saved,
            )
            assertEquals(null, coordinator.shared.stopJob)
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
            sessionPort.environments = listOf(env("stratum"), env("cac-live-test"), env("default"))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            coordinator.openChooser(backgroundScope)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals(listOf("stratum", "cac-live-test", "default"), chooser?.environments?.map { it.name })
            assertEquals("stratum", chooser?.selectedEnvironment)
            assertEquals("cac-live-test", chooser?.project)
            assertEquals(false, chooser?.isLoadingEnvironments)
        }

    @Test
    fun `chooser falls back to the saved default when the daemon is unreachable`() =
        runTest {
            sessionPort.listEnvironmentsFailure = CacRemoteException.Unreachable()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            coordinator.openChooser(backgroundScope)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals(listOf("stratum"), chooser?.environments?.map { it.name })
            assertEquals("stratum", chooser?.selectedEnvironment)
            assertEquals(true, chooser?.envLoadFailed)
        }

    @Test
    fun `chooser env-load retry clears the failure and reloads environments to success`() =
        runTest {
            sessionPort.listEnvironmentsFailure = CacRemoteException.Unreachable()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            var chooser = coordinator.uiState.value.chooser
            assertEquals(true, chooser?.envLoadFailed)
            assertEquals(listOf("stratum"), chooser?.environments?.map { it.name })
            assertEquals("stratum", chooser?.selectedEnvironment)

            sessionPort.listEnvironmentsFailure = null
            sessionPort.environments = listOf(env("enclave"), env("stratum"))
            coordinator.refreshChooser(backgroundScope, reloadEnvironments = true)
            runCurrent()

            chooser = coordinator.uiState.value.chooser
            assertEquals(false, chooser?.envLoadFailed)
            assertEquals(false, chooser?.isLoadingEnvironments)
            assertEquals(listOf("enclave", "stratum"), chooser?.environments?.map { it.name })
            assertEquals("stratum", chooser?.selectedEnvironment)
        }

    @Test
    fun `chooser env-load retry while already loading is a no-op`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            val loadsBefore = sessionPort.toolCalls.count { it == "listEnvironments" }

            coordinator.openChooser(backgroundScope)
            coordinator.refreshChooser(backgroundScope, reloadEnvironments = true)
            runCurrent()

            assertEquals(1, sessionPort.toolCalls.count { it == "listEnvironments" } - loadsBefore)
            assertEquals(false, coordinator.uiState.value.chooser?.isLoadingEnvironments)
            assertEquals(listOf("stratum"), coordinator.uiState.value.chooser?.environments?.map { it.name })
        }

    @Test
    fun `chooser env-load retry failure re-applies the saved-default fallback`() =
        runTest {
            sessionPort.environments = listOf(env("enclave"), env("stratum"))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(listOf("enclave", "stratum"), coordinator.uiState.value.chooser?.environments?.map { it.name })

            sessionPort.listEnvironmentsFailure = CacRemoteException.Unreachable()
            coordinator.refreshChooser(backgroundScope, reloadEnvironments = true)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals(true, chooser?.envLoadFailed)
            assertEquals(listOf("stratum"), chooser?.environments?.map { it.name })
            assertEquals("stratum", chooser?.selectedEnvironment)
        }

    @Test
    fun `chooser env-load failure with no saved default clears the selection`() =
        runTest {
            settingsFlow.value =
                fixture.configuredSettings.copy(
                    cacConfig = CacConfig(defaultEnvironment = "", defaultProject = ""),
                )
            sessionPort.listEnvironmentsFailure = CacRemoteException.Unreachable()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            coordinator.openChooser(backgroundScope)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals(true, chooser?.envLoadFailed)
            assertEquals(emptyList<WorkbenchEnvironmentRowUi>(), chooser?.environments)
            assertEquals("", chooser?.selectedEnvironment)
        }

    @Test
    fun `dismissing the chooser cancels a pending environment load`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            val loadsBefore = sessionPort.toolCalls.count { it == "listEnvironments" }

            coordinator.openChooser(backgroundScope)
            coordinator.dismissChooser()
            runCurrent()

            assertEquals(loadsBefore, sessionPort.toolCalls.count { it == "listEnvironments" })
            assertEquals(null, coordinator.uiState.value.chooser)
        }

    @Test
    fun `chooser rows carry bound repo status version and checkpoint`() =
        runTest {
            sessionPort.environments =
                listOf(
                    env(
                        "enclave",
                        repoSlug = "shippopotamuslabs/enclave",
                        status = CacEnvironmentStatus.PUBLISHED,
                        version = 3,
                        checkpointRef = "ckpt-abc",
                    ),
                    env("drafty", repoSlug = "a/one", status = CacEnvironmentStatus.DRAFT),
                )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            coordinator.openChooser(backgroundScope)
            runCurrent()

            val rows = coordinator.uiState.value.chooser?.environments
            assertEquals(2, rows?.size)
            assertEquals("shippopotamuslabs/enclave", rows?.firstOrNull()?.repoSlug)
            assertEquals(CacEnvironmentReviewStatusUi.Published, rows?.firstOrNull()?.status)
            assertEquals(3, rows?.firstOrNull()?.version)
            assertEquals("ckpt-abc", rows?.firstOrNull()?.checkpointRef)
            assertEquals(CacEnvironmentReviewStatusUi.Draft, rows?.getOrNull(1)?.status)
        }

    @Test
    fun `chooser search query and repo picker step update sheet state`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState =
                GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/one")))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            assertEquals(CacChooserStepUi.Browse(), coordinator.uiState.value.chooser?.step)
            coordinator.onChooserSearchQueryChange("stra")
            coordinator.onFromGitHubClicked()
            assertEquals(CacChooserStepUi.RepoPicker(), coordinator.uiState.value.chooser?.step)
            assertEquals("", (coordinator.uiState.value.chooser?.step as CacChooserStepUi.RepoPicker).searchQuery)

            coordinator.onChooserSearchQueryChange("one")
            coordinator.onRepoPickerBack()
            assertEquals(CacChooserStepUi.Browse(), coordinator.uiState.value.chooser?.step)
            assertEquals("", (coordinator.uiState.value.chooser?.step as CacChooserStepUi.Browse).searchQuery)

            coordinator.onChooserSearchQueryChange("stra")
            assertEquals("stra", (coordinator.uiState.value.chooser?.step as CacChooserStepUi.Browse).searchQuery)
        }

    @Test
    fun `from github is a no-op while the picker is hidden`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            assertEquals(GitHubRepoPickerUiState.Hidden, coordinator.uiState.value.chooser?.repoPicker)
            coordinator.onFromGitHubClicked()
            assertEquals(CacChooserStepUi.Browse(), coordinator.uiState.value.chooser?.step)
        }

    @Test
    fun `chooser query blank passes rows through unchanged`() {
        val rows =
            listOf(
                WorkbenchEnvironmentRowUi(name = "enclave", repoSlug = "shippopotamuslabs/enclave"),
                WorkbenchEnvironmentRowUi(name = "stratum", repoSlug = "shippopotamuslabs/stratum"),
            )

        assertEquals(rows, rows.filteredByChooserQuery(""))
        assertEquals(rows, rows.filteredByChooserQuery("   "))
        assertTrue(rows === rows.filteredByChooserQuery(""))
    }

    @Test
    fun `chooser query matches name ignoreCase with trim`() {
        val rows =
            listOf(
                WorkbenchEnvironmentRowUi(name = "enclave", repoSlug = "shippopotamuslabs/enclave"),
                WorkbenchEnvironmentRowUi(name = "stratum", repoSlug = "shippopotamuslabs/stratum"),
            )

        assertEquals(listOf(rows[0]), rows.filteredByChooserQuery("  ENC "))
    }

    @Test
    fun `chooser query matches repoSlug ignoreCase`() {
        val rows =
            listOf(
                WorkbenchEnvironmentRowUi(name = "enclave", repoSlug = "shippopotamuslabs/enclave"),
                WorkbenchEnvironmentRowUi(name = "stratum", repoSlug = "shippopotamuslabs/stratum"),
            )

        assertEquals(listOf(rows[1]), rows.filteredByChooserQuery("STRATUM"))
        assertEquals(listOf(rows[0]), rows.filteredByChooserQuery("shippopotamuslabs/enclave"))
    }

    @Test
    fun `chooser query with no match returns empty`() {
        val rows =
            listOf(
                WorkbenchEnvironmentRowUi(name = "enclave", repoSlug = "shippopotamuslabs/enclave"),
            )

        assertEquals(emptyList<WorkbenchEnvironmentRowUi>(), rows.filteredByChooserQuery("missing"))
    }

    @Test
    fun `starting from the chooser creates the binding and the banner follows`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"), env("default"))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.onEnvironmentSelected("default")

            coordinator.requestStart(backgroundScope)
            assertEquals(null, coordinator.uiState.value.chooser)
            runCurrent()
            assertTrue(lifecyclePort.calls.contains("createAndBind:chat-1"))
            assertEquals("default", lifecyclePort.binding("chat-1")?.environment)
            assertEquals("cac-live-test", lifecyclePort.binding("chat-1")?.project)
            assertEquals(
                CacSessionPhaseUi.RUNNING,
                coordinator.uiState.value.banner
                    ?.phase,
            )
        }

    @Test
    fun `start failure surfaces the typed copy through the error handler`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            lifecyclePort.createAndBindFailure = CacRemoteException.Unauthorized
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.requestStart(backgroundScope)
            runCurrent()

            assertEquals(false, coordinator.uiState.value.isStarting)
            assertTrue(lifecyclePort.calls.contains("createAndBind:chat-1"))
            assertTrue(errorHandler.handledUserMessages.any { it.contains("Sign in again") })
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
    fun `signing out after a live session hides the chooser`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals("stratum", coordinator.uiState.value.chooser?.selectedEnvironment)

            fixture.entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            runCurrent()

            assertEquals(CacAccessUi.Hidden, coordinator.uiState.value.access)
            assertEquals(null, coordinator.uiState.value.chooser)
        }

    @Test
    fun `start in flight blocks a second chooser open until creation settles`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.requestStart(backgroundScope)
            assertEquals(true, coordinator.uiState.value.isStarting)
            coordinator.openChooser(backgroundScope)
            runCurrent()

            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals(false, coordinator.uiState.value.isStarting)
            assertEquals(1, lifecyclePort.calls.count { it.startsWith("createAndBind:") })
        }

    @Test
    fun `openChooser works in a fresh chat without persisting until start`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            chatIdFlow.value = null
            var ensureCalls = 0
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            coordinator.openChooser(backgroundScope)
            runCurrent()

            assertEquals("stratum", coordinator.uiState.value.chooser?.selectedEnvironment)
            assertTrue(sessionPort.toolCalls.contains("listEnvironments"))
            assertEquals(0, ensureCalls)

            fixture.activeChatIdOwner.ensureHandler = {
                ensureCalls++
                com.browntowndev.enclave.domain.model.chat.ChatId("fresh-chat-1")
            }
            coordinator.requestStart(backgroundScope)
            runCurrent()

            assertEquals(1, ensureCalls)
            assertTrue(lifecyclePort.calls.contains("createAndBind:fresh-chat-1"))
        }

    @Test
    fun `start surfaces an error when persisting a fresh chat fails`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            chatIdFlow.value = null
            fixture.activeChatIdOwner.ensureHandler = {
                throw IllegalStateException("disk full")
            }
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.requestStart(backgroundScope)
            runCurrent()

            assertEquals(false, coordinator.uiState.value.isStarting)
            assertTrue(lifecyclePort.calls.none { it.startsWith("createAndBind:") })
            assertEquals(1, errorHandler.handledRequests.size)
            val startRequest = errorHandler.handledRequests.single()
            assertEquals(ChatOperationNames.CAC_SESSION_START, startRequest.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, startRequest.classification)
            assertEquals(OperationErrorType.HTTP_5XX, startRequest.errorType)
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

    @Test
    fun `repo picker connected lists repositories and selection binds the start payload`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/one", "cac-live-test")))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(GitHubRepoPickerUiState.Ready(listOf("a/one", "cac-live-test")), coordinator.uiState.value.chooser?.repoPicker)
            assertEquals("cac-live-test", coordinator.uiState.value.chooser?.project)
            coordinator.onRepositorySelected("a/one")
            coordinator.requestStart(backgroundScope)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals("a/one", lifecyclePort.binding("chat-1")?.project)
            assertEquals("stratum", lifecyclePort.binding("chat-1")?.environment)
        }

    @Test
    fun `repo picker disconnected empty failure no longer block browse start and hidden preselects saved project`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(GitHubRepoPickerUiState.Disconnected(), coordinator.uiState.value.chooser?.repoPicker)
            coordinator.requestStart(backgroundScope)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals("cac-live-test", lifecyclePort.binding("chat-1")?.project)
            coordinator.stopSession(backgroundScope)
            runCurrent()

            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", emptyList()))
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(GitHubRepoPickerUiState.Empty, coordinator.uiState.value.chooser?.repoPicker)
            coordinator.requestStart(backgroundScope)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals("cac-live-test", lifecyclePort.binding("chat-1")?.project)
            coordinator.stopSession(backgroundScope)
            runCurrent()

            gitHubPort.failure = GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(GitHubRepoPickerUiState.Failed(), coordinator.uiState.value.chooser?.repoPicker)
            coordinator.requestStart(backgroundScope)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals("cac-live-test", lifecyclePort.binding("chat-1")?.project)
            coordinator.stopSession(backgroundScope)
            runCurrent()

            gitHubPort.failure = null
            gitHubPort.seededState = GitHubConnectionResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(GitHubRepoPickerUiState.Hidden, coordinator.uiState.value.chooser?.repoPicker)
            assertEquals("cac-live-test", coordinator.uiState.value.chooser?.project)
            coordinator.requestStart(backgroundScope)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals("cac-live-test", lifecyclePort.binding("chat-1")?.project)
        }

    @Test
    fun `browse start is not blocked by a disconnected repo picker`() =
        runTest {
            sessionPort.environments = listOf(env("stratum", repoSlug = "octocat/stratum"))
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals(CacAccessUi.Live, coordinator.uiState.value.access)
            assertEquals(false, chooser?.isLoadingEnvironments)
            assertEquals(false, chooser?.isStartBlocked)
            assertEquals("stratum", chooser?.selectedEnvironment)
            assertEquals(GitHubRepoPickerUiState.Disconnected(), chooser?.repoPicker)
            assertEquals(true, chooser?.canStart)

            val exitTraces =
                telemetry.emittedDecisionTraceOutcomes.filter {
                    it.surface == DecisionSurface.SESSION_GATE && it.point == DecisionTracePoint.GATE_EXIT
                }
            assertEquals(1, exitTraces.size)
            val exit = exitTraces.single()
            assertEquals(true, exit.gateAllowed)
            assertEquals(null, exit.gateBlockReason)
            assertEquals(EntitlementStateKind.ENTITLED, exit.entitlementStateKind)
            assertEquals(CacAccess.Live, exit.cacAccess)
            assertEquals(true, exit.settled)

            coordinator.requestStart(backgroundScope)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals("stratum", lifecyclePort.binding("chat-1")?.environment)
            assertEquals("cac-live-test", lifecyclePort.binding("chat-1")?.project)
        }

    @Test
    fun `browse start is not blocked by a ready picker with a blank saved project`() =
        runTest {
            settingsFlow.value =
                fixture.configuredSettings.copy(
                    cacConfig = CacConfig(defaultEnvironment = "stratum", defaultProject = ""),
                )
            sessionPort.environments = listOf(env("stratum", repoSlug = "octocat/stratum"))
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/one")))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals(GitHubRepoPickerUiState.Ready(listOf("a/one")), chooser?.repoPicker)
            assertEquals("", chooser?.project)
            assertEquals("stratum", chooser?.selectedEnvironment)
            assertEquals(false, chooser?.isStartBlocked)
            assertEquals(true, chooser?.canStart)

            coordinator.requestStart(backgroundScope)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals("stratum", lifecyclePort.binding("chat-1")?.environment)
            // The blank project goes in as null; the fake substitutes its own default.
            assertEquals("default", lifecyclePort.binding("chat-1")?.project)
        }

    @Test
    fun `repo picker step still requires a chosen repository`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/one")))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals("", coordinator.uiState.value.chooser?.project)

            coordinator.onFromGitHubClicked()
            assertEquals(CacChooserStepUi.RepoPicker(), coordinator.uiState.value.chooser?.step)
            assertEquals(false, coordinator.uiState.value.chooser?.canStart)
            coordinator.requestStart(backgroundScope)
            runCurrent()
            assertEquals(CacChooserStepUi.RepoPicker(), coordinator.uiState.value.chooser?.step)
            assertTrue(lifecyclePort.calls.none { it.startsWith("createAndBind:") })
            coordinator.onRepoPickerContinue(backgroundScope)
            runCurrent()
            assertEquals(CacChooserStepUi.RepoPicker(), coordinator.uiState.value.chooser?.step)
            assertTrue(lifecyclePort.calls.none { it.startsWith("createAndBind:") })
        }

    @Test
    fun `opening the chooser emits a session gate trace at open`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            val gateTraces =
                telemetry.emittedDecisionTraceOutcomes.filter { it.surface == DecisionSurface.SESSION_GATE }
            val entryTraces = gateTraces.filter { it.point == DecisionTracePoint.GATE_ENTRY }
            assertEquals(1, entryTraces.size)
            assertEquals(1, gateTraces.count { it.point == DecisionTracePoint.GATE_EXIT })
            val trace = entryTraces.single()
            assertEquals(DecisionTracePoint.GATE_ENTRY, trace.point)
            assertEquals(EntitlementStateKind.ENTITLED, trace.entitlementStateKind)
            assertEquals(CacAccess.Live, trace.cacAccess)
            assertEquals(true, trace.settled)
        }

    @Test
    fun `session gate exit trace reports a draft selected environment as blocked`() =
        runTest {
            sessionPort.environments = listOf(env("stratum", status = CacEnvironmentStatus.DRAFT))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals("stratum", chooser?.selectedEnvironment)
            assertEquals(true, chooser?.isStartBlocked)
            assertEquals(false, chooser?.canStart)

            val exitTraces =
                telemetry.emittedDecisionTraceOutcomes.filter {
                    it.surface == DecisionSurface.SESSION_GATE && it.point == DecisionTracePoint.GATE_EXIT
                }
            assertEquals(1, exitTraces.size)
            val exit = exitTraces.single()
            assertEquals(false, exit.gateAllowed)
            assertEquals(GateBlockReason.ENVIRONMENT_NOT_PUBLISHED, exit.gateBlockReason)
            assertEquals(EntitlementStateKind.ENTITLED, exit.entitlementStateKind)
            assertEquals(CacAccess.Live, exit.cacAccess)
        }

    @Test
    fun `repo picker retry supersedes an in-flight load`() =
        runTest {
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("old/one")))
            gitHubPort.stateDelayMillis = 1_000
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent(); gitHubPort.stateDelayMillis = 0
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("new/one")))
            coordinator.onRepoRetry(backgroundScope)
            runCurrent()
            assertEquals(GitHubRepoPickerUiState.Ready(listOf("new/one")), coordinator.uiState.value.chooser?.repoPicker)
        }

    @Test
    fun `resume refresh flips disconnected picker to ready and preserves the project`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(GitHubRepoPickerUiState.Disconnected(), coordinator.uiState.value.chooser?.repoPicker)
            assertEquals("cac-live-test", coordinator.uiState.value.chooser?.project)

            gitHubPort.seededState =
                GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/one", "cac-live-test")))
            coordinator.refreshChooser(backgroundScope)
            runCurrent()

            assertEquals(
                GitHubRepoPickerUiState.Ready(listOf("a/one", "cac-live-test")),
                coordinator.uiState.value.chooser?.repoPicker,
            )
            assertEquals("cac-live-test", coordinator.uiState.value.chooser?.project)
        }

    @Test
    fun `resume refresh with no chooser open leaves ui state unchanged`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.dismissChooser()

            // A Connected state that would flip the picker to Ready if the
            // chooser were open (see the resume-refresh test above).
            gitHubPort.seededState =
                GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/one", "cac-live-test")))
            val stateBefore = coordinator.uiState.value
            coordinator.refreshChooser(backgroundScope)
            runCurrent()

            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals(stateBefore, coordinator.uiState.value)
        }

    @Test
    fun `connect click with an invalid url keeps the connect view with an error`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
            // seededConnectUrl defaults to "" in the fake, so fetchValid returns null.
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            var openedUrl: String? = null
            coordinator.onRepoConnectClick(backgroundScope) { openedUrl = it }
            runCurrent()

            assertEquals(null, openedUrl)
            val picker = coordinator.uiState.value.chooser?.repoPicker
            assertTrue(picker is GitHubRepoPickerUiState.Disconnected)
            assertEquals(GITHUB_CONNECT_FAILED_COPY, (picker as GitHubRepoPickerUiState.Disconnected).message)
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.cac.github.connect", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.VALIDATION_FAILED, request.errorType)
            assertEquals("CAC repo picker browser open failed (IllegalArgumentException)", request.devMessage)
        }

    @Test
    fun `browser open failure keeps the connect view with an error`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            coordinator.onBrowserOpenFailed(IllegalStateException("no browser"))

            val picker = coordinator.uiState.value.chooser?.repoPicker
            assertTrue(picker is GitHubRepoPickerUiState.Disconnected)
            assertEquals(GITHUB_CONNECT_FAILED_COPY, (picker as GitHubRepoPickerUiState.Disconnected).message)
            val request = errorHandler.handledRequests.single()
            assertEquals("chat.cac.github.connect", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals(GITHUB_CONNECT_FAILED_COPY, request.userMessage)
            assertEquals("CAC repo picker browser open failed (IllegalStateException)", request.devMessage)
        }

    @Test
    fun `browser open failure after dismissing the chooser records no outcome`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.dismissChooser()

            coordinator.onBrowserOpenFailed(IllegalStateException("no browser"))

            assertTrue(errorHandler.handledRequests.isEmpty())
            assertEquals(null, coordinator.uiState.value.chooser)
        }

    // ENC-1338: a failed connect tap from Empty (connected, zero
    // repositories) surfaces Failed, never a false Disconnected.
    @Test
    fun `browser open failure from empty picker surfaces Failed not Disconnected`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState = GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", emptyList()))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            assertEquals(GitHubRepoPickerUiState.Empty, coordinator.uiState.value.chooser?.repoPicker)

            coordinator.onBrowserOpenFailed(IllegalStateException("no browser"))

            assertEquals(
                GitHubRepoPickerUiState.Failed(GITHUB_CONNECT_FAILED_COPY),
                coordinator.uiState.value.chooser?.repoPicker,
            )
            assertEquals(listOf("chat.cac.github.connect"), errorHandler.handledOperationNames)
        }

    @Test
    fun `rapid double tap on repo connect click launches only one browser request`() =
        runTest {
            val connectGate = CompletableDeferred<GitHubConnectionResult<String>>()
            var connectCalls = 0
            val gatedGitHubPort = gatedGitHubPort {
                connectCalls++
                connectGate.await()
            }
            val localCoordinator = fixture.coordinatorWithGitHubPort(gatedGitHubPort)
            sessionPort.environments = listOf(env("stratum"))
            localCoordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            localCoordinator.openChooser(backgroundScope)
            runCurrent()

            val openedUrls = mutableListOf<String>()
            localCoordinator.onRepoConnectClick(backgroundScope) { openedUrls += it }
            localCoordinator.onRepoConnectClick(backgroundScope) { openedUrls += it }
            runCurrent()

            connectGate.complete(GitHubConnectionResult.Success("https://github.com/apps/enclave/installations/new"))
            runCurrent()

            assertEquals(1, connectCalls)
            assertEquals(listOf("https://github.com/apps/enclave/installations/new"), openedUrls)
        }

    @Test
    fun `dismissing chooser cancels an in-flight repo connect click`() =
        runTest {
            val connectGate = CompletableDeferred<GitHubConnectionResult<String>>()
            val localCoordinator = fixture.coordinatorWithGitHubPort(gatedGitHubPort { connectGate.await() })
            sessionPort.environments = listOf(env("stratum"))
            localCoordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            localCoordinator.openChooser(backgroundScope)
            runCurrent()

            val openedUrls = mutableListOf<String>()
            localCoordinator.onRepoConnectClick(backgroundScope) { openedUrls += it }
            runCurrent()
            val inFlightJob = checkNotNull(localCoordinator.chooserJobs.repoConnectJob)
            localCoordinator.dismissChooser()
            assertTrue(inFlightJob.isCancelled)
            assertEquals(null, localCoordinator.chooserJobs.repoConnectJob)
            connectGate.complete(GitHubConnectionResult.Success("https://github.com/apps/enclave/installations/new"))
            runCurrent()

            assertEquals(emptyList<String>(), openedUrls)
        }

    @Test
    fun `repository load exception routes through error handler and sets Failed picker`() =
        runTest {
            val throwingGitHubPort =
                object : GitHubConnectionPort {
                    override suspend fun getConnectionState(): GitHubConnectionResult<GitHubConnectionState> {
                        throw IllegalStateException("boom")
                    }

                    override suspend fun getConnectUrl() = GitHubConnectionResult.Success("")

                    override suspend fun disconnect() = GitHubConnectionResult.Success(Unit)
                }
            val localCoordinator = fixture.coordinatorWithGitHubPort(throwingGitHubPort)
            sessionPort.environments = listOf(env("stratum"))
            localCoordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            localCoordinator.openChooser(backgroundScope)
            runCurrent()

            assertEquals(GitHubRepoPickerUiState.Failed(), localCoordinator.uiState.value.chooser?.repoPicker)
            val request = errorHandler.handledRequests.single()
            assertEquals(ChatOperationNames.CAC_REPOSITORIES_LOAD, request.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertTrue(request.cause is IllegalStateException)
            assertTrue(request.devMessage?.contains("IllegalStateException") == true)
        }

    private fun gatedGitHubPort(onConnect: suspend () -> GitHubConnectionResult<String>): GitHubConnectionPort =
        object : GitHubConnectionPort {
            override suspend fun getConnectionState() =
                GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)

            override suspend fun getConnectUrl(): GitHubConnectionResult<String> = onConnect()

            override suspend fun disconnect() = GitHubConnectionResult.Success(Unit)
        }

    @Test
    fun `continue with a bound repo selects the existing environment without binding`() =
        runTest {
            sessionPort.environments =
                listOf(
                    env("enclave", repoSlug = "a/one", status = CacEnvironmentStatus.PUBLISHED),
                    env("stratum"),
                )
            gitHubPort.seededState =
                GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/one", "b/two")))
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.onFromGitHubClicked()
            coordinator.onRepositorySelected("a/one")

            coordinator.onRepoPickerContinue(backgroundScope)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals("enclave", chooser?.selectedEnvironment)
            assertEquals("a/one", chooser?.project)
            assertEquals(null, chooser?.justAddedEnvironment)
            assertEquals(CacChooserStepUi.Browse(), chooser?.step)
            assertEquals(emptyList<Any>(), environmentPort.listEnvironments())
        }

    @Test
    fun `continue with a new repo creates and selects the derived environment`() =
        runTest {
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState =
                GitHubConnectionResult.Success(
                    GitHubConnectionState.Connected("octocat", listOf("octocat/new-thing", "cac-live-test")),
                )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.onFromGitHubClicked()
            coordinator.onRepositorySelected("octocat/new-thing")

            coordinator.onRepoPickerContinue(backgroundScope)
            runCurrent()

            val created = environmentPort.listEnvironments()
            assertEquals(listOf("octocat-new-thing"), created.map { it.name })
            assertEquals("octocat/new-thing", created.single().repoSlug)
            val chooser = coordinator.uiState.value.chooser
            assertEquals("octocat-new-thing", chooser?.selectedEnvironment)
            assertEquals("octocat/new-thing", chooser?.project)
            assertEquals("octocat-new-thing", chooser?.justAddedEnvironment)
            assertEquals(CacChooserStepUi.Browse(), chooser?.step)
            assertEquals(CacEnvironmentReviewStatusUi.Draft, chooser?.environments?.lastOrNull()?.status)
        }

    @Test
    fun `bind failure stays in the picker with binding failed`() =
        runTest {
            environmentPort.remoteError = CacRemoteException.Unreachable()
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState =
                GitHubConnectionResult.Success(
                    GitHubConnectionState.Connected("octocat", listOf("octocat/new-thing", "cac-live-test")),
                )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.onFromGitHubClicked()
            coordinator.onRepositorySelected("octocat/new-thing")

            coordinator.onRepoPickerContinue(backgroundScope)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals(
                CacChooserStepUi.RepoPicker(binding = CacChooserStepUi.RepoPicker.BindState.Failed),
                chooser?.step,
            )
            assertEquals("stratum", chooser?.selectedEnvironment)
        }

    @Test
    fun `draft row blocks start while a published row allows it`() =
        runTest {
            sessionPort.environments =
                listOf(
                    env("drafty", repoSlug = "a/one", status = CacEnvironmentStatus.DRAFT),
                    env("pub", repoSlug = "b/two", status = CacEnvironmentStatus.PUBLISHED),
                )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            assertEquals("drafty", coordinator.uiState.value.chooser?.selectedEnvironment)
            assertEquals(true, coordinator.uiState.value.chooser?.isStartBlocked)
            coordinator.requestStart(backgroundScope)
            runCurrent()
            assertEquals("drafty", coordinator.uiState.value.chooser?.selectedEnvironment)
            assertTrue(lifecyclePort.calls.none { it.startsWith("createAndBind:") })

            coordinator.onEnvironmentSelected("pub")
            assertEquals(false, coordinator.uiState.value.chooser?.isStartBlocked)
            coordinator.requestStart(backgroundScope)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals("pub", lifecyclePort.binding("chat-1")?.environment)
        }

    @Test
    fun `back during binding cancels the bind and stays on browse`() =
        runTest {
            environmentPort.createEnvironmentDelayMillis = 1_000
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState =
                GitHubConnectionResult.Success(
                    GitHubConnectionState.Connected("octocat", listOf("octocat/new-thing")),
                )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.onFromGitHubClicked()
            coordinator.onRepositorySelected("octocat/new-thing")

            coordinator.onRepoPickerContinue(backgroundScope)
            assertEquals(
                CacChooserStepUi.RepoPicker.BindState.Binding,
                (coordinator.uiState.value.chooser?.step as CacChooserStepUi.RepoPicker).binding,
            )
            coordinator.onRepoPickerBack()
            runCurrent()
            runCurrent()
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals(CacChooserStepUi.Browse(), chooser?.step)
            assertEquals(null, chooser?.justAddedEnvironment)
            assertEquals("stratum", chooser?.selectedEnvironment)
            assertEquals(emptyList<Any>(), environmentPort.listEnvironments())
        }

    @Test
    fun `entitlement flip during binding clears the chooser and cancels the bind`() =
        runTest {
            environmentPort.createEnvironmentDelayMillis = 1_000
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState =
                GitHubConnectionResult.Success(
                    GitHubConnectionState.Connected("octocat", listOf("octocat/new-thing")),
                )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.onFromGitHubClicked()
            coordinator.onRepositorySelected("octocat/new-thing")
            coordinator.onRepoPickerContinue(backgroundScope)

            fixture.entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            runCurrent()
            runCurrent()
            runCurrent()

            assertEquals(null, coordinator.uiState.value.chooser)
            assertEquals(emptyList<Any>(), environmentPort.listEnvironments())

            fixture.entitlementPort.setEntitlementState(EntitlementState.Entitled())
            runCurrent()
            assertEquals(null, coordinator.uiState.value.chooser)
        }

    @Test
    fun `bind success selects the daemon-returned summary name over the derived name`() =
        runTest {
            environmentPort.createEnvironmentNameOverride = "Octocat-New-Thing"
            sessionPort.environments = listOf(env("stratum"))
            gitHubPort.seededState =
                GitHubConnectionResult.Success(
                    GitHubConnectionState.Connected("octocat", listOf("octocat/new-thing")),
                )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.onFromGitHubClicked()
            coordinator.onRepositorySelected("octocat/new-thing")

            coordinator.onRepoPickerContinue(backgroundScope)
            runCurrent()

            val chooser = coordinator.uiState.value.chooser
            assertEquals("Octocat-New-Thing", chooser?.selectedEnvironment)
            assertEquals("Octocat-New-Thing", chooser?.justAddedEnvironment)
            assertEquals("octocat/new-thing", chooser?.project)
            assertEquals(CacChooserStepUi.Browse(), chooser?.step)
            assertEquals("Octocat-New-Thing", chooser?.environments?.lastOrNull()?.name)
        }
    // Dock (ENC-1425): counts ride the published banner; the pure derivation
    // stays the phase source. Session "session-1" is the fixture binding's.
    private fun seedDockData(branch: String = "enc-1425-dock") {
        sessionPort.seedState(
            CacSessionState(
                sessionId = "session-1",
                status = CacSessionStatus.RUNNING,
                todos =
                    listOf(
                        CacTodoItem(text = "one", status = CacTodoItem.STATUS_DONE),
                        CacTodoItem(text = "two", status = CacTodoItem.STATUS_DONE),
                        CacTodoItem(text = "three"),
                    ),
            ),
        )
        fixture.workingDiffPort.seed(
            CacWorkingDiff(
                sessionId = "session-1",
                baseRef = "main",
                baseSha = "a".repeat(40),
                headSha = "b".repeat(40),
                truncated = false,
                fileMaxBytes = 65536,
                totalMaxBytes = 524288,
                files =
                    listOf(
                        CacWorkingDiffFile(
                            path = "README.md",
                            oldPath = null,
                            status = CacWorkingDiffFileStatus.MODIFIED,
                            additions = 3,
                            deletions = 1,
                            binary = false,
                            unifiedDiff = "",
                            hunks = emptyList(),
                            truncated = false,
                        ),
                        CacWorkingDiffFile(
                            path = "New.kt",
                            oldPath = null,
                            status = CacWorkingDiffFileStatus.ADDED,
                            additions = 2,
                            deletions = 1,
                            binary = false,
                            unifiedDiff = "",
                            hunks = emptyList(),
                            truncated = false,
                        ),
                    ),
            ),
        )
        fixture.pullRequestPort.seed(
            "session-1",
            GitHubPrFixtures.mergeReadyPullRequest.copy(
                ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 42),
                state = GitHubPullRequestState.OPEN,
                headBranch = branch,
            ),
        )
        fixture.pullRequestPort.seed(
            "session-1",
            GitHubPrFixtures.mergeReadyPullRequest.copy(
                ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 43),
                state = GitHubPullRequestState.CLOSED,
                headBranch = branch,
            ),
        )
    }

    @Test
    fun `dock counts populate on binding`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            val banner = coordinator.uiState.value.banner
            assertEquals(CacSessionPhaseUi.RUNNING, banner?.phase)
            assertEquals("enc-1425-dock", banner?.branch)
            assertEquals(CacDockChangesUi(additions = 5, deletions = 2), banner?.changes)
            assertEquals(CacDockStepsUi(done = 2, total = 3), banner?.steps)
            assertEquals(CacDockPullRequestsUi(total = 2, open = 1), banner?.pullRequests)
        }

    @Test
    fun `dock counts reset on chat switch`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            assertEquals("enc-1425-dock", coordinator.uiState.value.banner?.branch)

            chatIdFlow.value = "chat-2"
            runCurrent()
            assertEquals(null, coordinator.uiState.value.banner)

            lifecyclePort.seed(binding(chatId = "chat-2").copy(sessionId = "session-2"))
            runCurrent()
            runCurrent()
            val banner = coordinator.uiState.value.banner
            assertEquals(CacSessionPhaseUi.RUNNING, banner?.phase)
            assertEquals(null, banner?.branch)
            assertEquals(null, banner?.changes)
            assertEquals(null, banner?.steps)
            assertEquals(null, banner?.pullRequests)
        }

    @Test
    fun `branch change resets stale changes until a fresh diff loads`() =
        runTest {
            seedDockData(branch = "branch-a")
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            assertEquals("branch-a", coordinator.uiState.value.banner?.branch)
            assertEquals(CacDockChangesUi(additions = 5, deletions = 2), coordinator.uiState.value.banner?.changes)

            // New head branch, and the fresh diff fetch fails this cycle:
            // the old branch's changes must not render against branch-b.
            fixture.pullRequestPort.seed(
                "session-1",
                GitHubPrFixtures.mergeReadyPullRequest.copy(
                    ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 42),
                    state = GitHubPullRequestState.OPEN,
                    headBranch = "branch-b",
                ),
            )
            fixture.workingDiffPort.failure =
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 42L))
            runCurrent()
            runCurrent()

            var banner = coordinator.uiState.value.banner
            assertEquals("branch-b", banner?.branch)
            assertEquals(null, banner?.changes)
            // Snapshot semantics: todos fetched with the branch change are
            // still the previous branch's set, so the Steps pill hides
            // until a differing todo set arrives.
            assertEquals(null, banner?.steps)

            fixture.workingDiffPort.failure = null
            sessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    todos = listOf(CacTodoItem(text = "new-branch-step")),
                ),
            )
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 43L))
            runCurrent()
            runCurrent()

            banner = coordinator.uiState.value.banner
            assertEquals("branch-b", banner?.branch)
            assertEquals(CacDockChangesUi(additions = 5, deletions = 2), banner?.changes)
            assertEquals(CacDockStepsUi(done = 0, total = 1), banner?.steps)
        }

    @Test
    fun `steps pill is preserved when the state fetch fails and clears on empty success`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            assertEquals(CacDockStepsUi(done = 2, total = 3), coordinator.uiState.value.banner?.steps)

            sessionPort.getStateFailure = CacRemoteException.Unreachable()
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 11L))
            runCurrent()
            runCurrent()
            assertEquals(CacDockStepsUi(done = 2, total = 3), coordinator.uiState.value.banner?.steps)

            sessionPort.getStateFailure = null
            sessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    todos = emptyList(),
                ),
            )
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 12L))
            runCurrent()
            runCurrent()
            assertEquals(null, coordinator.uiState.value.banner?.steps)
        }

    @Test
    fun `branch label clears when the PR list succeeds empty`() =
        runTest {
            seedDockData(branch = "branch-a")
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            assertEquals("branch-a", coordinator.uiState.value.banner?.branch)

            fixture.pullRequestPort.unlinkAllPullRequests("session-1")
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 21L))
            runCurrent()
            runCurrent()

            val banner = coordinator.uiState.value.banner
            assertEquals(null, banner?.branch)
            assertEquals(CacDockPullRequestsUi(total = 0, open = 0), banner?.pullRequests)
        }

    @Test
    fun `identical binding republication refetches after an all-failed cycle`() =
        runTest {
            sessionPort.getStateFailure = CacRemoteException.Unreachable()
            fixture.workingDiffPort.failure =
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            fixture.pullRequestPort.failure =
                GitHubPrResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            assertEquals(null, coordinator.uiState.value.banner?.changes)

            sessionPort.getStateFailure = null
            fixture.workingDiffPort.failure = null
            fixture.pullRequestPort.failure = null
            seedDockData()
            // Identical binding (same signature): only the cleared signature
            // after the all-failed cycle lets this refetch.
            coordinator.publishBanner(binding())
            runCurrent()
            runCurrent()

            val banner = coordinator.uiState.value.banner
            assertEquals("enc-1425-dock", banner?.branch)
            assertEquals(CacDockChangesUi(additions = 5, deletions = 2), banner?.changes)
            assertEquals(CacDockStepsUi(done = 2, total = 3), banner?.steps)
        }

    @Test
    fun `dock fetch failures degrade silently and recover on the next refresh`() =
        runTest {
            sessionPort.getStateFailure = CacRemoteException.Unreachable()
            fixture.workingDiffPort.failure =
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            fixture.pullRequestPort.failure =
                GitHubPrResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()

            var banner = coordinator.uiState.value.banner
            assertEquals(CacSessionPhaseUi.RUNNING, banner?.phase)
            assertEquals(null, banner?.branch)
            assertEquals(null, banner?.changes)
            assertEquals(null, banner?.steps)
            assertEquals(null, banner?.pullRequests)

            sessionPort.getStateFailure = null
            fixture.workingDiffPort.failure = null
            fixture.pullRequestPort.failure = null
            seedDockData()
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 7L))
            runCurrent()
            runCurrent()

            banner = coordinator.uiState.value.banner
            assertEquals("enc-1425-dock", banner?.branch)
            assertEquals(CacDockChangesUi(additions = 5, deletions = 2), banner?.changes)
            assertEquals(CacDockStepsUi(done = 2, total = 3), banner?.steps)
            assertEquals(CacDockPullRequestsUi(total = 2, open = 1), banner?.pullRequests)
        }

    // Steps sheet (ENC-1426): rows ride the same dock fetch as the pill
    // counts and follow the same branch snapshot rule.
    @Test
    fun `steps sheet opens with rows mapped by kind`() =
        runTest {
            sessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    todos =
                        listOf(
                            CacTodoItem(text = "first", status = CacTodoItem.STATUS_DONE),
                            CacTodoItem(text = "second", status = CacTodoItem.STATUS_IN_PROGRESS),
                            CacTodoItem(text = "third"),
                            CacTodoItem(text = "fourth", status = "waiting"),
                        ),
                ),
            )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            assertEquals(CacDockStepsUi(done = 1, total = 4), coordinator.uiState.value.banner?.steps)

            coordinator.onStepsClick()

            val sheet = coordinator.uiState.value.stepsSheet
            assertEquals(true, sheet.visible)
            assertEquals(null, sheet.branch)
            assertEquals(listOf("first", "second", "third", "fourth"), sheet.rows.map { it.text })
            assertEquals(
                listOf(
                    CacStepKindUi.DONE,
                    CacStepKindUi.IN_PROGRESS,
                    CacStepKindUi.PENDING,
                    CacStepKindUi.PENDING,
                ),
                sheet.rows.map { it.kind },
            )
            assertEquals(1, sheet.done)
            assertEquals(4, sheet.total)
        }

    @Test
    fun `steps sheet dismiss hides and retains rows for the next open`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()

            coordinator.onStepsClick()
            assertEquals(true, coordinator.uiState.value.stepsSheet.visible)

            coordinator.onStepsSheetDismiss()

            val sheet = coordinator.uiState.value.stepsSheet
            assertEquals(false, sheet.visible)
            assertEquals(listOf("one", "two", "three"), sheet.rows.map { it.text })

            coordinator.onStepsClick()
            assertEquals(true, coordinator.uiState.value.stepsSheet.visible)
            assertEquals(3, coordinator.uiState.value.stepsSheet.rows.size)
        }

    @Test
    fun `steps sheet open without a steps pill is a no-op`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            coordinator.onStepsClick()

            assertEquals(CacStepsSheetUiState(), coordinator.uiState.value.stepsSheet)
        }

    @Test
    fun `steps sheet opening triggers a fresh dock fetch`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            val fetchesBefore = sessionPort.calls.count { it == "getState:session-1" }

            coordinator.onStepsClick()
            runCurrent()

            assertTrue(sessionPort.calls.count { it == "getState:session-1" } > fetchesBefore)
            assertEquals(true, coordinator.uiState.value.stepsSheet.visible)
        }

    @Test
    fun `steps sheet resets on chat switch`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onStepsClick()
            assertEquals(true, coordinator.uiState.value.stepsSheet.visible)

            chatIdFlow.value = "chat-2"
            runCurrent()

            assertEquals(CacStepsSheetUiState(), coordinator.uiState.value.stepsSheet)
        }

    @Test
    fun `steps sheet keeps last rows when the state fetch fails`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onStepsClick()

            sessionPort.getStateFailure = CacRemoteException.Unreachable()
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 11L))
            runCurrent()
            runCurrent()

            val sheet = coordinator.uiState.value.stepsSheet
            assertEquals(true, sheet.visible)
            assertEquals(listOf("one", "two", "three"), sheet.rows.map { it.text })
            assertEquals(
                listOf(CacStepKindUi.DONE, CacStepKindUi.DONE, CacStepKindUi.PENDING),
                sheet.rows.map { it.kind },
            )
        }

    @Test
    fun `steps sheet clears rows on empty success while staying open`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onStepsClick()

            sessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    todos = emptyList(),
                ),
            )
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 12L))
            runCurrent()
            runCurrent()

            val sheet = coordinator.uiState.value.stepsSheet
            assertEquals(true, sheet.visible)
            assertEquals(emptyList<CacStepRowUi>(), sheet.rows)
            assertEquals(0, sheet.done)
            assertEquals(0, sheet.total)
            assertEquals(null, coordinator.uiState.value.banner?.steps)
        }

    @Test
    fun `steps sheet rows hide under the branch snapshot until a differing set arrives`() =
        runTest {
            seedDockData(branch = "branch-a")
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onStepsClick()
            assertEquals(3, coordinator.uiState.value.stepsSheet.rows.size)

            fixture.pullRequestPort.seed(
                "session-1",
                GitHubPrFixtures.mergeReadyPullRequest.copy(
                    ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 42),
                    state = GitHubPullRequestState.OPEN,
                    headBranch = "branch-b",
                ),
            )
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 42L))
            runCurrent()
            runCurrent()

            var sheet = coordinator.uiState.value.stepsSheet
            assertEquals("branch-b", coordinator.uiState.value.banner?.branch)
            assertEquals(null, coordinator.uiState.value.banner?.steps)
            assertEquals(emptyList<CacStepRowUi>(), sheet.rows)

            sessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    todos = listOf(CacTodoItem(text = "new-branch-step")),
                ),
            )
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 43L))
            runCurrent()
            runCurrent()

            sheet = coordinator.uiState.value.stepsSheet
            assertEquals(listOf("new-branch-step"), sheet.rows.map { it.text })
            assertEquals(listOf(CacStepKindUi.PENDING), sheet.rows.map { it.kind })
            assertEquals(CacDockStepsUi(done = 0, total = 1), coordinator.uiState.value.banner?.steps)
            // Single store: pill counts derive from the published rows.
            assertEquals(coordinator.uiState.value.banner?.steps?.done, sheet.done)
            assertEquals(coordinator.uiState.value.banner?.steps?.total, sheet.total)
        }

    @Test
    fun `branch change with failed state fetch snapshots the next successful set`() =
        runTest {
            seedDockData(branch = "branch-a")
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            assertEquals("branch-a", coordinator.uiState.value.banner?.branch)
            assertEquals(CacDockStepsUi(done = 2, total = 3), coordinator.uiState.value.banner?.steps)

            // Branch change lands while the state fetch fails: no snapshot
            // can be captured this cycle, so the next successful set must
            // be snapshotted instead of shown as the new branch's steps.
            fixture.pullRequestPort.seed(
                "session-1",
                GitHubPrFixtures.mergeReadyPullRequest.copy(
                    ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 42),
                    state = GitHubPullRequestState.OPEN,
                    headBranch = "branch-b",
                ),
            )
            sessionPort.getStateFailure = CacRemoteException.Unreachable()
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 51L))
            runCurrent()
            runCurrent()

            var banner = coordinator.uiState.value.banner
            assertEquals("branch-b", banner?.branch)
            assertEquals(null, banner?.steps)
            assertEquals(emptyList<CacStepRowUi>(), coordinator.uiState.value.stepsSheet.rows)

            // Success with the same (previous branch) todos: still hidden.
            sessionPort.getStateFailure = null
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 52L))
            runCurrent()
            runCurrent()

            banner = coordinator.uiState.value.banner
            assertEquals(null, banner?.steps)
            assertEquals(emptyList<CacStepRowUi>(), coordinator.uiState.value.stepsSheet.rows)
            assertEquals("branch-b", coordinator.uiState.value.stepsSheet.branch)

            // A differing set is the new branch's steps: pill and rows show.
            sessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    todos = listOf(CacTodoItem(text = "new-branch-step")),
                ),
            )
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 53L))
            runCurrent()
            runCurrent()

            banner = coordinator.uiState.value.banner
            assertEquals(CacDockStepsUi(done = 0, total = 1), banner?.steps)
            val sheet = coordinator.uiState.value.stepsSheet
            assertEquals(listOf("new-branch-step"), sheet.rows.map { it.text })
            assertEquals(banner?.steps?.done, sheet.done)
            assertEquals(banner?.steps?.total, sheet.total)
        }

    // Changes sheet (ENC-1427): rows ride the same dock fetch as the pill
    // counts and follow the same branch scoping.
    @Test
    fun `changes sheet opens with rows mapped from the dock diff`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            assertEquals(CacDockChangesUi(additions = 5, deletions = 2), coordinator.uiState.value.banner?.changes)

            coordinator.onChangesClick()

            val sheet = coordinator.uiState.value.changesSheet
            assertEquals(true, sheet.visible)
            assertEquals(false, sheet.clean)
            assertEquals(
                listOf(
                    CacChangeRowUi(
                        path = "README.md",
                        fileName = "README.md",
                        directory = null,
                        additions = 3,
                        deletions = 1,
                    ),
                    CacChangeRowUi(
                        path = "New.kt",
                        fileName = "New.kt",
                        directory = null,
                        additions = 2,
                        deletions = 1,
                    ),
                ),
                sheet.rows,
            )
            assertEquals(5, sheet.additions)
            assertEquals(2, sheet.deletions)
        }

    @Test
    fun `changes sheet rows derive directory from nested paths`() =
        runTest {
            seedDockData()
            fixture.workingDiffPort.seed(
                CacWorkingDiff(
                    sessionId = "session-1",
                    baseRef = "main",
                    baseSha = "a".repeat(40),
                    headSha = "b".repeat(40),
                    truncated = false,
                    fileMaxBytes = 65536,
                    totalMaxBytes = 524288,
                    files =
                        listOf(
                            CacWorkingDiffFile(
                                path = "core/data/cac/CacThing.kt",
                                oldPath = null,
                                status = CacWorkingDiffFileStatus.MODIFIED,
                                additions = 4,
                                deletions = 2,
                                binary = false,
                                unifiedDiff = "",
                                hunks = emptyList(),
                                truncated = false,
                            ),
                            CacWorkingDiffFile(
                                path = "feature/chat/NewName.kt",
                                oldPath = "feature/chat/OldName.kt",
                                status = CacWorkingDiffFileStatus.MODIFIED,
                                additions = 1,
                                deletions = 1,
                                binary = false,
                                unifiedDiff = "",
                                hunks = emptyList(),
                                truncated = false,
                            ),
                            CacWorkingDiffFile(
                                path = "gone.kt",
                                oldPath = null,
                                status = CacWorkingDiffFileStatus.DELETED,
                                additions = 0,
                                deletions = 7,
                                binary = false,
                                unifiedDiff = "",
                                hunks = emptyList(),
                                truncated = false,
                            ),
                        ),
                ),
            )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()

            coordinator.onChangesClick()

            val rows = coordinator.uiState.value.changesSheet.rows
            assertEquals("CacThing.kt", rows[0].fileName)
            assertEquals("core/data/cac", rows[0].directory)
            assertEquals("feature/chat", rows[1].directory)
            assertEquals("feature/chat/NewName.kt", rows[1].path)
            assertEquals(null, rows[2].directory)
        }

    @Test
    fun `changes sheet dismiss hides and retains rows for the next open`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()

            coordinator.onChangesClick()
            assertEquals(true, coordinator.uiState.value.changesSheet.visible)

            coordinator.onChangesSheetDismiss()

            val sheet = coordinator.uiState.value.changesSheet
            assertEquals(false, sheet.visible)
            assertEquals(listOf("README.md", "New.kt"), sheet.rows.map { it.fileName })

            coordinator.onChangesClick()
            assertEquals(true, coordinator.uiState.value.changesSheet.visible)
            assertEquals(2, coordinator.uiState.value.changesSheet.rows.size)
        }

    @Test
    fun `changes sheet file click hides the sheet`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onChangesClick()
            assertEquals(true, coordinator.uiState.value.changesSheet.visible)

            coordinator.onChangesSheetFileClick()

            assertEquals(false, coordinator.uiState.value.changesSheet.visible)
            assertEquals(2, coordinator.uiState.value.changesSheet.rows.size)
        }

    @Test
    fun `changes sheet open without a changes pill is a no-op`() =
        runTest {
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()

            coordinator.onChangesClick()

            assertEquals(CacChangesSheetUiState(), coordinator.uiState.value.changesSheet)
        }

    @Test
    fun `changes sheet opening triggers a fresh dock fetch`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            val fetchesBefore = sessionPort.calls.count { it == "getState:session-1" }

            coordinator.onChangesClick()
            runCurrent()

            assertTrue(sessionPort.calls.count { it == "getState:session-1" } > fetchesBefore)
            assertEquals(true, coordinator.uiState.value.changesSheet.visible)
        }

    @Test
    fun `changes sheet resets on chat switch`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onChangesClick()
            assertEquals(true, coordinator.uiState.value.changesSheet.visible)

            chatIdFlow.value = "chat-2"
            runCurrent()

            assertEquals(CacChangesSheetUiState(), coordinator.uiState.value.changesSheet)
        }

    @Test
    fun `changes sheet keeps last rows when the diff fetch fails`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onChangesClick()

            fixture.workingDiffPort.failure =
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 11L))
            runCurrent()
            runCurrent()

            val sheet = coordinator.uiState.value.changesSheet
            assertEquals(true, sheet.visible)
            assertEquals(listOf("README.md", "New.kt"), sheet.rows.map { it.fileName })
            assertEquals(false, sheet.clean)
            assertEquals(CacDockChangesUi(additions = 5, deletions = 2), coordinator.uiState.value.banner?.changes)
        }

    @Test
    fun `changes sheet clean success replaces rows and shows the zero pill`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onChangesClick()
            assertEquals(2, coordinator.uiState.value.changesSheet.rows.size)

            fixture.workingDiffPort.seed(
                CacWorkingDiff(
                    sessionId = "session-1",
                    baseRef = "main",
                    baseSha = "a".repeat(40),
                    headSha = "a".repeat(40),
                    truncated = false,
                    fileMaxBytes = 65536,
                    totalMaxBytes = 524288,
                    files = emptyList(),
                ),
            )
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 12L))
            runCurrent()
            runCurrent()

            val sheet = coordinator.uiState.value.changesSheet
            assertEquals(true, sheet.visible)
            assertEquals(true, sheet.clean)
            assertEquals(emptyList<CacChangeRowUi>(), sheet.rows)
            assertEquals(CacDockChangesUi(additions = 0, deletions = 0), coordinator.uiState.value.banner?.changes)
        }

    @Test
    fun `changes sheet rows clear on branch change until a fresh diff loads`() =
        runTest {
            seedDockData(branch = "branch-a")
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onChangesClick()
            assertEquals(2, coordinator.uiState.value.changesSheet.rows.size)

            fixture.pullRequestPort.seed(
                "session-1",
                GitHubPrFixtures.mergeReadyPullRequest.copy(
                    ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 42),
                    state = GitHubPullRequestState.OPEN,
                    headBranch = "branch-b",
                ),
            )
            fixture.workingDiffPort.failure =
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 42L))
            runCurrent()
            runCurrent()

            var sheet = coordinator.uiState.value.changesSheet
            assertEquals("branch-b", coordinator.uiState.value.banner?.branch)
            assertEquals(null, coordinator.uiState.value.banner?.changes)
            assertEquals(emptyList<CacChangeRowUi>(), sheet.rows)
            assertEquals(false, sheet.clean)

            fixture.workingDiffPort.failure = null
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 43L))
            runCurrent()
            runCurrent()

            sheet = coordinator.uiState.value.changesSheet
            assertEquals(listOf("README.md", "New.kt"), sheet.rows.map { it.fileName })
            assertEquals(CacDockChangesUi(additions = 5, deletions = 2), coordinator.uiState.value.banner?.changes)
        }

    // PR sheet (ENC-1428): rows ride the same dock fetch as the pill;
    // the pill routes single-PR straight to detail, many/zero to the sheet.
    private fun seedPrSheetData() {
        seedDockData()
        fixture.pullRequestPort.seed(
            "session-1",
            GitHubPrFixtures.mergeReadyPullRequest.copy(
                ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 46),
                title = "draft work",
                state = GitHubPullRequestState.OPEN,
                isDraft = true,
                additions = 2,
                deletions = 0,
                headBranch = "enc-1425-dock",
            ),
        )
        fixture.pullRequestPort.seed(
            "session-1",
            GitHubPrFixtures.mergeReadyPullRequest.copy(
                ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 47),
                title = "merged work",
                state = GitHubPullRequestState.MERGED,
                additions = 409,
                deletions = 111,
                headBranch = "enc-1425-dock",
            ),
        )
    }

    @Test
    fun `pr sheet opens with rows mapped by kind including draft`() =
        runTest {
            seedPrSheetData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            assertEquals(CacDockPullRequestsUi(total = 4, open = 2), coordinator.uiState.value.banner?.pullRequests)

            coordinator.onPrsClick {}

            val sheet = coordinator.uiState.value.prSheet
            assertEquals(true, sheet.visible)
            assertEquals(CacPrTabUi.ALL, sheet.selectedTab)
            assertEquals(listOf(42, 43, 46, 47), sheet.rows.map { it.number })
            assertEquals(
                listOf(
                    CacPrStateKindUi.OPEN,
                    CacPrStateKindUi.CLOSED,
                    CacPrStateKindUi.DRAFT,
                    CacPrStateKindUi.MERGED,
                ),
                sheet.rows.map { it.stateKind },
            )
            assertEquals(409, sheet.rows[3].additions)
            assertEquals(111, sheet.rows[3].deletions)
        }

    @Test
    fun `prs pill with one PR navigates to its detail instead of the sheet`() =
        runTest {
            fixture.pullRequestPort.seed(
                "session-1",
                GitHubPrFixtures.mergeReadyPullRequest.copy(
                    ref = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 42),
                    state = GitHubPullRequestState.OPEN,
                    headBranch = "enc-1425-dock",
                ),
            )
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            assertEquals(CacDockPullRequestsUi(total = 1, open = 1), coordinator.uiState.value.banner?.pullRequests)

            var navigatedTo: Int? = null
            coordinator.onPrsClick { number -> navigatedTo = number }

            assertEquals(42, navigatedTo)
            assertEquals(false, coordinator.uiState.value.prSheet.visible)
        }

    @Test
    fun `prs pill with zero PRs opens the empty sheet`() =
        runTest {
            fixture.pullRequestPort.unlinkAllPullRequests("session-1")
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            assertEquals(CacDockPullRequestsUi(total = 0, open = 0), coordinator.uiState.value.banner?.pullRequests)

            var navigated = false
            coordinator.onPrsClick { navigated = true }
            runCurrent()

            assertEquals(false, navigated)
            val sheet = coordinator.uiState.value.prSheet
            assertEquals(true, sheet.visible)
            assertEquals(emptyList<Int>(), sheet.rows.map { it.number })
        }

    @Test
    fun `pr sheet tabs filter rows by kind without refetching`() =
        runTest {
            seedPrSheetData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onPrsClick {}
            val fetchesBefore = fixture.pullRequestPort.linkedFetchCount

            coordinator.onPrSheetTabSelected(CacPrTabUi.DRAFT)
            assertEquals(listOf(46), coordinator.uiState.value.prSheet.filteredRows.map { it.number })

            coordinator.onPrSheetTabSelected(CacPrTabUi.OPEN)
            assertEquals(listOf(42), coordinator.uiState.value.prSheet.filteredRows.map { it.number })

            coordinator.onPrSheetTabSelected(CacPrTabUi.MERGED)
            assertEquals(listOf(47), coordinator.uiState.value.prSheet.filteredRows.map { it.number })

            coordinator.onPrSheetTabSelected(CacPrTabUi.ALL)
            assertEquals(listOf(42, 43, 46, 47), coordinator.uiState.value.prSheet.filteredRows.map { it.number })
            assertEquals(fetchesBefore, fixture.pullRequestPort.linkedFetchCount)
        }

    @Test
    fun `pr sheet row click dismisses and resets the tab`() =
        runTest {
            seedPrSheetData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onPrsClick {}
            coordinator.onPrSheetTabSelected(CacPrTabUi.MERGED)
            assertEquals(true, coordinator.uiState.value.prSheet.visible)

            coordinator.onPrSheetRowClick()

            val sheet = coordinator.uiState.value.prSheet
            assertEquals(false, sheet.visible)
            assertEquals(CacPrTabUi.ALL, sheet.selectedTab)
            assertEquals(4, sheet.rows.size)
        }

    @Test
    fun `pr sheet dismiss hides and resets the tab`() =
        runTest {
            seedPrSheetData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onPrsClick {}
            coordinator.onPrSheetTabSelected(CacPrTabUi.CLOSED)

            coordinator.onPrSheetDismiss()

            val sheet = coordinator.uiState.value.prSheet
            assertEquals(false, sheet.visible)
            assertEquals(CacPrTabUi.ALL, sheet.selectedTab)
        }

    @Test
    fun `pr sheet keeps last rows when the PR fetch fails`() =
        runTest {
            seedPrSheetData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onPrsClick {}

            fixture.pullRequestPort.failure =
                GitHubPrResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            lifecyclePort.seed(binding().copy(updatedAtEpochMs = 11L))
            runCurrent()
            runCurrent()

            val sheet = coordinator.uiState.value.prSheet
            assertEquals(true, sheet.visible)
            assertEquals(listOf(42, 43, 46, 47), sheet.rows.map { it.number })
            assertEquals(CacDockPullRequestsUi(total = 4, open = 2), coordinator.uiState.value.banner?.pullRequests)
        }

    @Test
    fun `pr sheet opening triggers a fresh dock fetch`() =
        runTest {
            seedPrSheetData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            val fetchesBefore = fixture.pullRequestPort.linkedFetchCount

            coordinator.onPrsClick {}
            runCurrent()

            assertTrue(fixture.pullRequestPort.linkedFetchCount > fetchesBefore)
            assertEquals(true, coordinator.uiState.value.prSheet.visible)
        }

    @Test
    fun `pr sheet resets on chat switch`() =
        runTest {
            seedPrSheetData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onPrsClick {}
            coordinator.onPrSheetTabSelected(CacPrTabUi.MERGED)
            assertEquals(true, coordinator.uiState.value.prSheet.visible)

            chatIdFlow.value = "chat-2"
            runCurrent()

            assertEquals(CacPrSheetUiState(), coordinator.uiState.value.prSheet)
        }

    @Test
    fun `pr sheet open without a binding is a no-op`() =
        runTest {
            coordinator.openPrSheet()
            assertEquals(CacPrSheetUiState(), coordinator.uiState.value.prSheet)
        }

    @Test
    fun `observer chat switch reset clears the pr sheet`() =
        runTest {
            val observer =
                CacSessionAccessObserver(
                    uiState = coordinator._uiState,
                    shared = coordinator.shared,
                    observeCacBindingUseCase =
                        com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase(lifecyclePort),
                    observeEntitlementStateUseCase =
                        com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase(
                            fixture.entitlementPort,
                        ),
                    hooks =
                        CacSessionObserverHooks(
                            telemetry = fixture.telemetry,
                            publishBinding = {},
                            onChatSwitchReset = {},
                            checkPendingEnvironmentApproval = {},
                            cancelChooserJobs = {},
                        ),
                )
            coordinator._uiState.update {
                it.copy(
                    prSheet =
                        CacPrSheetUiState(
                            visible = true,
                            selectedTab = CacPrTabUi.MERGED,
                            rows =
                                listOf(
                                    com.browntowndev.enclave.feature.chat.CacPrRowUi(
                                        number = 42,
                                        title = "stale row",
                                        stateKind = CacPrStateKindUi.MERGED,
                                        additions = 1,
                                        deletions = 1,
                                    ),
                                ),
                        ),
                )
            }

            observer.resetForChatSwitch("chat-2")
            runCurrent()

            assertEquals(CacPrSheetUiState(), coordinator.uiState.value.prSheet)
        }

    @Test
    fun `sheets survive access loss and regain with rows and visibility intact`() =
        runTest {
            seedDockData()
            coordinator.start(backgroundScope, chatIdFlow, settingsFlow)
            runCurrent()
            lifecyclePort.seed(binding())
            runCurrent()
            runCurrent()
            coordinator.onChangesClick()
            coordinator.onStepsClick()
            coordinator.onPrsClick {}
            assertEquals(true, coordinator.uiState.value.changesSheet.visible)
            assertEquals(true, coordinator.uiState.value.stepsSheet.visible)
            assertEquals(true, coordinator.uiState.value.prSheet.visible)

            fixture.entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.banner)

            fixture.entitlementPort.setEntitlementState(EntitlementState.Entitled())
            runCurrent()

            val changes = coordinator.uiState.value.changesSheet
            assertEquals(true, changes.visible)
            assertEquals(listOf("README.md", "New.kt"), changes.rows.map { it.fileName })
            assertEquals(CacDockChangesUi(additions = 5, deletions = 2), coordinator.uiState.value.banner?.changes)
            val steps = coordinator.uiState.value.stepsSheet
            assertEquals(true, steps.visible)
            assertEquals(listOf("one", "two", "three"), steps.rows.map { it.text })
            assertEquals(CacDockStepsUi(done = 2, total = 3), coordinator.uiState.value.banner?.steps)
            val prSheet = coordinator.uiState.value.prSheet
            assertEquals(true, prSheet.visible)
            assertEquals(listOf(42, 43), prSheet.rows.map { it.number })
        }

}

class CacSessionCoordinatorApprovalPromptTest {
    private val fixture = CacSessionCoordinatorFixture()
    private val lifecyclePort = fixture.lifecyclePort
    private val sessionPort = fixture.sessionPort
    private val environmentPort = fixture.environmentPort
    private val coordinator = fixture.coordinator

    @Test
    fun `completed session with a pending approval environment surfaces the approval prompt`() =
        runTest {
            environmentPort.saveEnvironmentDraft(
                com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft(
                    name = "enclave-dev",
                    repoSlug = "octocat/enclave",
                    setupScript = "./setup.sh",
                ),
            )
            sessionPort.environments =
                listOf(
                    com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo(
                        name = "enclave-dev",
                        status = com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus.PENDING_APPROVAL,
                    ),
                )
            coordinator.start(backgroundScope, fixture.chatIdFlow, fixture.settingsFlow)
            runCurrent()
            lifecyclePort.seed(fixture.binding(status = CacSessionStatus.DONE))
            runCurrent()
            val prompt = coordinator.uiState.value.pendingEnvironmentApproval
            assertEquals("enclave-dev", prompt?.environmentName)
            assertEquals("octocat/enclave", prompt?.repoSlug)
            coordinator.clearPendingEnvironmentApproval()
            assertEquals(null, coordinator.uiState.value.pendingEnvironmentApproval)
        }

    @Test
    fun `completion while hidden surfaces the approval prompt when access returns to live`() =
        runTest {
            seedPendingApproval()
            fixture.entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            coordinator.start(backgroundScope, fixture.chatIdFlow, fixture.settingsFlow)
            runCurrent()
            lifecyclePort.seed(fixture.binding(status = CacSessionStatus.DONE))
            runCurrent()
            assertEquals(null, coordinator.uiState.value.pendingEnvironmentApproval)
            assertEquals(null, coordinator.uiState.value.banner)

            fixture.entitlementPort.setEntitlementState(EntitlementState.Entitled())
            runCurrent()

            val prompt = coordinator.uiState.value.pendingEnvironmentApproval
            assertEquals("enclave-dev", prompt?.environmentName)
            assertEquals(CacSessionPhaseUi.COMPLETE, coordinator.uiState.value.banner?.phase)
        }

    @Test
    fun `entitlement flicker restores a pending approval prompt`() =
        runTest {
            seedPendingApproval()
            coordinator.start(backgroundScope, fixture.chatIdFlow, fixture.settingsFlow)
            runCurrent()
            lifecyclePort.seed(fixture.binding(status = CacSessionStatus.DONE))
            runCurrent()
            assertEquals("enclave-dev", coordinator.uiState.value.pendingEnvironmentApproval?.environmentName)

            fixture.entitlementPort.setEntitlementState(EntitlementState.SignedOut)
            runCurrent()
            assertEquals(null, coordinator.uiState.value.pendingEnvironmentApproval)

            fixture.entitlementPort.setEntitlementState(EntitlementState.Entitled())
            runCurrent()

            assertEquals("enclave-dev", coordinator.uiState.value.pendingEnvironmentApproval?.environmentName)
        }

    @Test
    fun `live access click runs the live action and paywall access shows the paywall`() =
        runTest {
            coordinator.start(backgroundScope, fixture.chatIdFlow, fixture.settingsFlow)
            runCurrent()
            var liveClicks = 0
            coordinator.onCacAccessClick { liveClicks += 1 }
            assertEquals(1, liveClicks)

            fixture.entitlementPort.setEntitlementState(EntitlementState.NotEntitled)
            runCurrent()
            coordinator.onCacAccessClick { liveClicks += 1 }
            assertEquals(1, liveClicks)
            assertEquals(true, coordinator.uiState.value.pendingPaywall)
        }

    private suspend fun seedPendingApproval() {
        environmentPort.saveEnvironmentDraft(
            com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft(
                name = "enclave-dev",
                repoSlug = "octocat/enclave",
                setupScript = "./setup.sh",
            ),
        )
        sessionPort.environments =
            listOf(
                com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo(
                    name = "enclave-dev",
                    status = com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus.PENDING_APPROVAL,
                ),
            )
    }
}
