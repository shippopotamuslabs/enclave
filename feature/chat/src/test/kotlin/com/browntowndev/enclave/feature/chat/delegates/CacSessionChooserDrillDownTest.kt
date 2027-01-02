package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.cac.CacBranchSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint
import com.browntowndev.enclave.feature.chat.CacBranchesLoadStateUi
import com.browntowndev.enclave.feature.chat.CacCheckpointsLoadStateUi
import com.browntowndev.enclave.feature.chat.CacChooserModeUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacRestoreStateUi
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
}
