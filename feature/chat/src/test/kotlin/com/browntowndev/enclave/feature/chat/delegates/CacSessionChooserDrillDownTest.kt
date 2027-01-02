package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.cac.CacBranchSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint
import com.browntowndev.enclave.feature.chat.CacBranchesLoadStateUi
import com.browntowndev.enclave.feature.chat.CacCheckpointsLoadStateUi
import com.browntowndev.enclave.feature.chat.CacChooserModeUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.feature.chat.CacRestoreStateUi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneOffset

class CacSessionChooserDrillDownTest {
    private val fixture = CacSessionCoordinatorFixture()
    private val coordinator = fixture.coordinator
    private val sessionPort = fixture.sessionPort
    private val environmentPort = fixture.environmentPort
    private val lifecyclePort = fixture.lifecyclePort

    @Test
    fun `repo-bound env drill-down loads branches and checkpoints and forwards branch on start`() =
        runTest {
            sessionPort.environments = listOf(fixture.env("enclave", repoSlug = "shippopotamuslabs/enclave", version = 3))
            environmentPort.branchesByEnvironment["enclave"] =
                CacEnvironmentBranchList(
                    environment = "enclave",
                    repo = "shippopotamuslabs/enclave",
                    defaultBranch = "trunk",
                    branches =
                        listOf(
                            CacBranchSummary(name = "trunk", sha = "1111111abcdef", isProtected = true),
                            CacBranchSummary(name = "feat/drilldown", sha = "2222222abcdef"),
                        ),
                )
            sessionPort.checkpoints =
                listOf(
                    CacSessionCheckpoint(
                        checkpointId = "cp-1",
                        environment = "enclave",
                        branch = "feat/drilldown",
                        title = "Drill-down work",
                        takenAt = "2027-01-02T05:00:00Z",
                        expiresAt = "2099-02-01T05:00:00Z",
                        dirtyAtCapture = true,
                    ),
                )

            coordinator.start(backgroundScope, fixture.chatIdFlow, fixture.settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            coordinator.onEnvironmentDrillDown(backgroundScope, "enclave")
            runCurrent()

            val detail = coordinator.uiState.value.chooser?.step as CacChooserStepUi.EnvironmentDetail
            assertEquals(CacChooserModeUi.FRESH, detail.mode)
            assertEquals("trunk", detail.selectedBranch)
            assertEquals("cp-1", detail.selectedCheckpointId)
            val branches = detail.branchesState as CacBranchesLoadStateUi.Loaded
            assertEquals("trunk", branches.defaultBranch)
            assertEquals(true, branches.branches.first().isDefault)
            assertEquals("1111111", branches.branches.first().shortSha)

            coordinator.onChooserModeSelected(CacChooserModeUi.BRANCH)
            coordinator.onChooserBranchSelected("feat/drilldown")
            coordinator.requestStart(backgroundScope)
            runCurrent()

            assertNull(coordinator.uiState.value.chooser)
            assertEquals("feat/drilldown", lifecyclePort.lastBranch)
            assertNull(lifecyclePort.lastCheckpointId)
        }

    @Test
    fun `no-repo environment stays Fresh only and skips branch and checkpoint fetches`() =
        runTest {
            sessionPort.environments = listOf(fixture.env("default", repoSlug = ""))
            coordinator.start(backgroundScope, fixture.chatIdFlow, fixture.settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            coordinator.onEnvironmentDrillDown(backgroundScope, "default")
            runCurrent()

            val detail = coordinator.uiState.value.chooser?.step as CacChooserStepUi.EnvironmentDetail
            assertEquals(CacChooserModeUi.FRESH, detail.mode)
            assertEquals(CacBranchesLoadStateUi.Idle, detail.branchesState)
            assertEquals(CacCheckpointsLoadStateUi.Idle, detail.checkpointsState)

            coordinator.onChooserModeSelected(CacChooserModeUi.BRANCH)
            coordinator.onChooserModeSelected(CacChooserModeUi.RESUME)
            val after = coordinator.uiState.value.chooser?.step as CacChooserStepUi.EnvironmentDetail
            assertEquals(CacChooserModeUi.FRESH, after.mode)
            assertTrue(sessionPort.toolCalls.none { it == "listSessionCheckpoints" })
        }

    @Test
    fun `checkpoints group by branch newest-first and reconcile upstream deleted after branches load`() {
        val nowMs = Instant.parse("2027-01-02T12:00:00Z").toEpochMilli()
        val mapped =
            mapCheckpointsToLoadState(
                checkpoints =
                    listOf(
                        CacSessionCheckpoint(
                            checkpointId = "cp-old",
                            branch = "feat/old",
                            title = "Old",
                            takenAt = "2027-01-01T10:00:00Z",
                            expiresAt = "2027-01-12T12:00:00Z",
                            dirtyAtCapture = false,
                        ),
                        CacSessionCheckpoint(
                            checkpointId = "cp-new",
                            branch = "feat/old",
                            title = "New",
                            takenAt = "2027-01-02T10:00:00Z",
                            expiresAt = "2027-01-01T12:00:00Z",
                            dirtyAtCapture = true,
                        ),
                    ),
                liveBranchNames = null,
                nowEpochMs = nowMs,
                zoneId = ZoneOffset.UTC,
            )

        val group = mapped.groups.single()
        assertEquals(listOf("cp-new", "cp-old"), group.checkpoints.map { it.checkpointId })
        assertTrue(group.checkpoints[0].isExpired)
        assertFalse(group.checkpoints[1].isExpired)
        assertEquals(10, group.checkpoints[1].daysUntilExpiry)
        assertFalse(group.isUpstreamDeleted)

        val reconciled = reconcileUpstreamDeleted(mapped, liveBranchNames = setOf("main"))
        assertTrue(reconciled.groups.single().isUpstreamDeleted)
        assertTrue(reconciled.groups.single().checkpoints.all { it.isUpstreamDeleted })
    }

    @Test
    fun `restore failure keeps sheet open with error code, never falls back to fresh, and retry keeps checkpointId`() =
        runTest {
            sessionPort.environments = listOf(fixture.env("enclave", repoSlug = "shippopotamuslabs/enclave"))
            environmentPort.branchesByEnvironment["enclave"] =
                CacEnvironmentBranchList(
                    environment = "enclave",
                    repo = "shippopotamuslabs/enclave",
                    defaultBranch = "main",
                    branches = listOf(CacBranchSummary(name = "main", sha = "aaaaaaa")),
                )
            sessionPort.checkpoints =
                listOf(
                    CacSessionCheckpoint(
                        checkpointId = "cp-exp",
                        environment = "enclave",
                        branch = "feat/deleted",
                        title = "Keep local branch",
                        takenAt = "2027-01-02T05:00:00Z",
                        expiresAt = "2099-02-01T05:00:00Z",
                    ),
                )
            lifecyclePort.createAndBindFailure =
                CacRemoteException.CheckpointExpired(checkpointId = "cp-exp", detail = "Checkpoint expired on Jan 1")

            coordinator.start(backgroundScope, fixture.chatIdFlow, fixture.settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.onEnvironmentDrillDown(backgroundScope, "enclave")
            runCurrent()
            coordinator.onChooserModeSelected(CacChooserModeUi.RESUME)

            coordinator.requestStart(backgroundScope)
            runCurrent()

            val detail = coordinator.uiState.value.chooser?.step as? CacChooserStepUi.EnvironmentDetail
            assertNotNull(detail)
            val failed = detail!!.restoreState as CacRestoreStateUi.Failed
            assertEquals("cp-exp", failed.checkpointId)
            assertEquals("checkpoint_expired", failed.errorCode)
            assertEquals("Checkpoint expired on Jan 1", failed.detail)
            assertEquals(listOf("createAndBind:chat-1"), lifecyclePort.calls.filter { it.startsWith("createAndBind:") })
            assertEquals("cp-exp", lifecyclePort.lastCheckpointId)
            assertNull(lifecyclePort.binding("chat-1"))
            assertEquals(listOf("chat.cac.session.start"), fixture.errorHandler.handledOperationNames)
            assertEquals(listOf(FailureClassification.EXPECTED), fixture.errorHandler.handledClassifications)
            assertEquals(
                "Failed to restore CAC session from checkpoint",
                fixture.errorHandler.handledRequests.single().devMessage,
            )

            lifecyclePort.createAndBindFailure = null
            coordinator.onRetryRestore(backgroundScope)
            runCurrent()

            assertNull(coordinator.uiState.value.chooser)
            assertEquals(2, lifecyclePort.calls.count { it.startsWith("createAndBind:") })
            assertEquals("cp-exp", lifecyclePort.lastCheckpointId)
        }

    @Test
    fun `drill-down back from restore failed clears error instead of leaving Resume`() =
        runTest {
            sessionPort.environments = listOf(fixture.env("enclave", repoSlug = "shippopotamuslabs/enclave"))
            sessionPort.checkpoints =
                listOf(
                    CacSessionCheckpoint(
                        checkpointId = "cp-1",
                        environment = "enclave",
                        branch = "main",
                        title = "Work",
                        takenAt = "2027-01-02T05:00:00Z",
                        expiresAt = "2099-02-01T05:00:00Z",
                    ),
                )
            lifecyclePort.createAndBindFailure = CacRemoteException.CheckpointRestoreFailed("cp-1", "boom")

            coordinator.start(backgroundScope, fixture.chatIdFlow, fixture.settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()
            coordinator.onEnvironmentDrillDown(backgroundScope, "enclave")
            runCurrent()
            coordinator.onChooserModeSelected(CacChooserModeUi.RESUME)
            coordinator.requestStart(backgroundScope)
            runCurrent()

            coordinator.onDrillDownBack()
            val detail = coordinator.uiState.value.chooser?.step as CacChooserStepUi.EnvironmentDetail
            assertEquals(CacRestoreStateUi.Idle, detail.restoreState)
            assertEquals(CacChooserModeUi.RESUME, detail.mode)
        }

    @Test
    fun `late restore failure after binding persisted closes chooser without retry state and records outcome`() =
        runTest {
            seedEnclaveWithCheckpoint()
            lifecyclePort.createAndBindLateFailure = CacRemoteException.Unreachable()

            openEnclaveDetail()
            coordinator.onChooserModeSelected(CacChooserModeUi.RESUME)
            coordinator.requestStart(backgroundScope)
            runCurrent()

            assertNull(coordinator.uiState.value.chooser)
            assertNotNull(lifecyclePort.binding("chat-1"))
            assertEquals(1, lifecyclePort.calls.count { it.startsWith("createAndBind:") })
            assertEquals(listOf("chat.cac.session.start"), fixture.errorHandler.handledOperationNames)
            assertEquals(listOf(FailureClassification.EXPECTED), fixture.errorHandler.handledClassifications)
            assertEquals(
                "Failed to restore CAC session from checkpoint",
                fixture.errorHandler.handledRequests.single().devMessage,
            )
            assertTrue(fixture.errorHandler.handledThrowables.single() is CacRemoteException.Unreachable)
        }

    @Test
    fun `non-checkpoint remote restore failure before binding keeps failed retry state and records outcome`() =
        runTest {
            seedEnclaveWithCheckpoint()
            lifecyclePort.createAndBindFailure = CacRemoteException.Unreachable()

            openEnclaveDetail()
            coordinator.onChooserModeSelected(CacChooserModeUi.RESUME)
            coordinator.requestStart(backgroundScope)
            runCurrent()

            val detail = coordinator.uiState.value.chooser?.step as CacChooserStepUi.EnvironmentDetail
            val failed = detail.restoreState as CacRestoreStateUi.Failed
            assertEquals("cp-1", failed.checkpointId)
            assertEquals("checkpoint_restore_failed", failed.errorCode)
            assertNull(lifecyclePort.binding("chat-1"))
            assertEquals(listOf(FailureClassification.EXPECTED), fixture.errorHandler.handledClassifications)
        }

    @Test
    fun `generic restore failure before binding keeps failed state and records exceptional outcome`() =
        runTest {
            seedEnclaveWithCheckpoint()
            lifecyclePort.createAndBindGenericFailure = IllegalStateException("boom")

            openEnclaveDetail()
            coordinator.onChooserModeSelected(CacChooserModeUi.RESUME)
            coordinator.requestStart(backgroundScope)
            runCurrent()

            val detail = coordinator.uiState.value.chooser?.step as CacChooserStepUi.EnvironmentDetail
            val failed = detail.restoreState as CacRestoreStateUi.Failed
            assertEquals("cp-1", failed.checkpointId)
            assertEquals("boom", failed.detail)
            assertNull(lifecyclePort.binding("chat-1"))
            assertEquals(listOf(FailureClassification.EXCEPTIONAL), fixture.errorHandler.handledClassifications)
            assertEquals(
                "Failed to restore CAC session from checkpoint",
                fixture.errorHandler.handledRequests.single().devMessage,
            )
        }

    @Test
    fun `dismiss during restoring leaves chooser intact and success still closes it`() =
        runTest {
            seedEnclaveWithCheckpoint()

            openEnclaveDetail()
            coordinator.onChooserModeSelected(CacChooserModeUi.RESUME)
            coordinator.requestStart(backgroundScope)

            val restoring = coordinator.uiState.value.chooser?.step as CacChooserStepUi.EnvironmentDetail
            assertTrue(restoring.restoreState is CacRestoreStateUi.Restoring)

            coordinator.dismissChooser()
            val afterDismiss = coordinator.uiState.value.chooser?.step as CacChooserStepUi.EnvironmentDetail
            assertTrue(afterDismiss.restoreState is CacRestoreStateUi.Restoring)

            runCurrent()
            assertNull(coordinator.uiState.value.chooser)
        }

    @Test
    fun `dismiss after restore failure settles clears the chooser`() =
        runTest {
            seedEnclaveWithCheckpoint()
            lifecyclePort.createAndBindFailure =
                CacRemoteException.CheckpointExpired(checkpointId = "cp-1", detail = "Checkpoint expired")

            openEnclaveDetail()
            coordinator.onChooserModeSelected(CacChooserModeUi.RESUME)
            coordinator.requestStart(backgroundScope)
            runCurrent()

            coordinator.dismissChooser()
            assertNull(coordinator.uiState.value.chooser)
        }

    @Test
    fun `no-repo drill-down after repo drill-down starts with no project`() =
        runTest {
            sessionPort.environments =
                listOf(
                    fixture.env("enclave", repoSlug = "shippopotamuslabs/enclave"),
                    fixture.env("default", repoSlug = ""),
                )
            coordinator.start(backgroundScope, fixture.chatIdFlow, fixture.settingsFlow)
            runCurrent()
            coordinator.openChooser(backgroundScope)
            runCurrent()

            coordinator.onEnvironmentDrillDown(backgroundScope, "enclave")
            runCurrent()
            assertEquals("shippopotamuslabs/enclave", coordinator.uiState.value.chooser?.project)

            coordinator.onDrillDownBack()
            coordinator.onEnvironmentDrillDown(backgroundScope, "default")
            runCurrent()

            val chooser = coordinator.uiState.value.chooser!!
            assertEquals("", chooser.project)
            assertEquals("default", (chooser.step as CacChooserStepUi.EnvironmentDetail).environmentName)

            coordinator.requestStart(backgroundScope)
            runCurrent()
            assertEquals("default", lifecyclePort.lastCreateRequest?.environment)
            assertNull(lifecyclePort.lastCreateRequest?.project)
        }

    @Test
    fun `restore after environment reload uses drill-down environment not reloaded selection`() =
        runTest {
            seedEnclaveWithCheckpoint()

            openEnclaveDetail()
            coordinator.onChooserModeSelected(CacChooserModeUi.RESUME)

            sessionPort.environments = listOf(fixture.env("other", repoSlug = "octocat/other"))
            coordinator.refreshChooser(backgroundScope, reloadEnvironments = true)
            runCurrent()
            assertEquals("other", coordinator.uiState.value.chooser?.selectedEnvironment)

            coordinator.requestStart(backgroundScope)
            runCurrent()

            assertEquals("enclave", lifecyclePort.lastCreateRequest?.environment)
            assertEquals("cp-1", lifecyclePort.lastCreateRequest?.checkpointId)
            assertNull(coordinator.uiState.value.chooser)
        }

    private val mainBranchList =
        CacEnvironmentBranchList(
            environment = "enclave",
            repo = "shippopotamuslabs/enclave",
            defaultBranch = "main",
            branches = listOf(CacBranchSummary(name = "main", sha = "aaaaaaa")),
        )

    private fun checkpoint(checkpointId: String) =
        CacSessionCheckpoint(
            checkpointId = checkpointId,
            environment = "enclave",
            branch = "main",
            title = "Work",
            takenAt = "2027-01-02T05:00:00Z",
            expiresAt = "2099-02-01T05:00:00Z",
        )

    private fun TestScope.seedEnclaveWithCheckpoint(checkpointId: String = "cp-1") {
        sessionPort.environments = listOf(fixture.env("enclave", repoSlug = "shippopotamuslabs/enclave"))
        environmentPort.branchesByEnvironment["enclave"] = mainBranchList
        sessionPort.checkpoints = listOf(checkpoint(checkpointId))
    }

    private fun TestScope.openEnclaveDetail() {
        coordinator.start(backgroundScope, fixture.chatIdFlow, fixture.settingsFlow)
        runCurrent()
        coordinator.openChooser(backgroundScope)
        runCurrent()
        coordinator.onEnvironmentDrillDown(backgroundScope, "enclave")
        runCurrent()
    }
}
