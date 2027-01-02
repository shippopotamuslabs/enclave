package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacEnvironmentManagementPort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacBranchSummary
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentValidationError
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacEnvironmentManagementUseCasesTest {
    @Test
    fun `save get and approve succeed when revision token matches`() =
        runTest {
            val port = FakeCacEnvironmentManagementPort()
            val save = SaveCacEnvironmentDraftUseCase(port)
            val get = GetCacEnvironmentForApprovalUseCase(port)
            val approve = ApproveCacEnvironmentUseCase(port)

            val saved =
                save(
                    CacEnvironmentDraft(
                        name = "  my-env  ",
                        repoSlug = "  org/repo  ",
                        computeSpec = CacComputeSpec.Custom(vcpu = 4, ramGb = 12),
                        setupScript = "echo setup",
                    ),
                )
            assertTrue(saved is CacEnvironmentResult.Success)
            val summary = (saved as CacEnvironmentResult.Success).value as CacEnvironmentApprovalSummary.Daemon
            assertEquals("my-env", summary.name)
            assertEquals("org/repo", summary.repoSlug)
            assertEquals(CacComputeSpec.Custom(vcpu = 4, ramGb = 12), port.computeSpecFor("my-env"))
            assertEquals(CacEnvironmentStatus.PENDING_APPROVAL, summary.status)

            val fetched = get("my-env")
            assertEquals(CacEnvironmentResult.Success(summary), fetched)

            val approved = approve("my-env", summary.revisionToken)
            assertTrue(approved is CacEnvironmentResult.Success)
            assertEquals(CacEnvironmentStatus.APPROVED, (approved as CacEnvironmentResult.Success).value.status)
        }

    @Test
    fun `same-length script change produces distinct hash and invalidates stale token`() =
        runTest {
            val port = FakeCacEnvironmentManagementPort()
            val save = SaveCacEnvironmentDraftUseCase(port)
            val get = GetCacEnvironmentForApprovalUseCase(port)
            val approve = ApproveCacEnvironmentUseCase(port)

            val first =
                (
                    save(
                        CacEnvironmentDraft(
                            name = "env",
                            repoSlug = "org/repo",
                            setupScript = "echo aaaa",
                        ),
                    ) as CacEnvironmentResult.Success
                ).value as CacEnvironmentApprovalSummary.Daemon
            val second =
                (
                    save(
                        CacEnvironmentDraft(
                            name = "env",
                            repoSlug = "org/repo",
                            setupScript = "echo bbbb",
                        ),
                    ) as CacEnvironmentResult.Success
                ).value as CacEnvironmentApprovalSummary.Daemon

            assertNotEquals(first.scriptHash, second.scriptHash)
            assertNotEquals(first.revisionToken, second.revisionToken)

            assertEquals(CacEnvironmentResult.RevisionMismatch, approve("env", first.revisionToken))
            val current = (get("env") as CacEnvironmentResult.Success).value
            assertEquals(CacEnvironmentStatus.PENDING_APPROVAL, current.status)
        }

    @Test
    fun `save returns Invalid for invalid draft including dot segments`() =
        runTest {
            val save = SaveCacEnvironmentDraftUseCase(FakeCacEnvironmentManagementPort())
            val result = save(CacEnvironmentDraft(name = "", repoSlug = "../..", setupScript = ""))
            assertEquals(
                CacEnvironmentResult.Invalid(
                    listOf(
                        CacEnvironmentValidationError.BLANK_NAME,
                        CacEnvironmentValidationError.INVALID_REPO_SLUG,
                        CacEnvironmentValidationError.BLANK_SETUP_SCRIPT,
                    ),
                ),
                result,
            )
            assertTrue(
                save(CacEnvironmentDraft(name = "..", repoSlug = "org/repo", setupScript = "echo hi")) is CacEnvironmentResult.Invalid,
            )
            assertTrue(
                save(CacEnvironmentDraft(name = ".", repoSlug = "org/repo", setupScript = "echo hi")) is CacEnvironmentResult.Invalid,
            )
        }

    @Test
    fun `get approve and publish return InvalidInput on blank or dot-segment arguments`() =
        runTest {
            val port = FakeCacEnvironmentManagementPort()
            val get = GetCacEnvironmentForApprovalUseCase(port)
            val approve = ApproveCacEnvironmentUseCase(port)
            val publish = PublishCacEnvironmentUseCase(port)

            assertEquals(CacEnvironmentResult.InvalidInput, get("  "))
            assertEquals(CacEnvironmentResult.InvalidInput, get(".."))
            assertEquals(CacEnvironmentResult.InvalidInput, approve("env", " "))
            assertEquals(CacEnvironmentResult.InvalidInput, approve(" ", "token"))
            assertEquals(CacEnvironmentResult.InvalidInput, approve(".", "token"))
            assertEquals(CacEnvironmentResult.InvalidInput, publish("..", "token"))
        }

    @Test
    fun `remote exceptions map to RemoteFailure across all use cases`() =
        runTest {
            val port = FakeCacEnvironmentManagementPort().apply { remoteError = CacRemoteException.Unreachable() }
            val save = SaveCacEnvironmentDraftUseCase(port)
            val get = GetCacEnvironmentForApprovalUseCase(port)
            val approve = ApproveCacEnvironmentUseCase(port)

            assertTrue(
                save(CacEnvironmentDraft(name = "e", repoSlug = "o/r", setupScript = "s")) is CacEnvironmentResult.RemoteFailure,
            )
            assertTrue(get("e") is CacEnvironmentResult.RemoteFailure)
            assertTrue(approve("e", "t") is CacEnvironmentResult.RemoteFailure)
            assertTrue(PublishCacEnvironmentUseCase(port)("e", "t") is CacEnvironmentResult.RemoteFailure)
            assertTrue(ListCacEnvironmentSummariesUseCase(port)() is CacEnvironmentResult.RemoteFailure)
        }

    @Test
    fun `publish and list succeed and reject blank or stale input`() =
        runTest {
            val port = FakeCacEnvironmentManagementPort()
            val save = SaveCacEnvironmentDraftUseCase(port)
            val approve = ApproveCacEnvironmentUseCase(port)
            val publish = PublishCacEnvironmentUseCase(port)
            val list = ListCacEnvironmentSummariesUseCase(port)

            val saved =
                (
                    save(
                        CacEnvironmentDraft(
                            name = "my-env",
                            repoSlug = "org/repo",
                            setupScript = "echo setup",
                        ),
                    ) as CacEnvironmentResult.Success
                ).value as CacEnvironmentApprovalSummary.Daemon
            assertEquals(CacEnvironmentResult.InvalidInput, publish(" ", saved.revisionToken))
            assertEquals(CacEnvironmentResult.InvalidInput, publish("my-env", " "))
            assertEquals(CacEnvironmentResult.RevisionMismatch, publish("my-env", "stale"))

            approve("my-env", saved.revisionToken)
            val published = publish("my-env", saved.revisionToken)
            assertTrue(published is CacEnvironmentResult.Success)
            assertEquals(CacEnvironmentStatus.PUBLISHING, (published as CacEnvironmentResult.Success).value.status)

            val all = list()
            assertTrue(all is CacEnvironmentResult.Success)
            assertEquals(listOf("my-env"), (all as CacEnvironmentResult.Success).value.map { it.name })
        }

    @Test
    fun `bind creates env bound to repo with trimmed inputs`() =
        runTest {
            val port = FakeCacEnvironmentManagementPort()
            val bind = BindCacEnvironmentRepoUseCase(port)

            val result = bind("  octocat-enclave  ", "  octocat/enclave  ")
            assertTrue(result is CacEnvironmentResult.Success)
            val summary = (result as CacEnvironmentResult.Success).value
            assertEquals("octocat-enclave", summary.name)
            assertEquals("octocat/enclave", summary.repoSlug)
            assertEquals(CacEnvironmentStatus.DRAFT, summary.status)
            assertEquals(listOf(summary), port.listEnvironments())
        }

    @Test
    fun `bind returns InvalidInput for invalid name and Invalid for invalid slug`() =
        runTest {
            val bind = BindCacEnvironmentRepoUseCase(FakeCacEnvironmentManagementPort())

            assertEquals(CacEnvironmentResult.InvalidInput, bind("  ", "octocat/enclave"))
            assertEquals(CacEnvironmentResult.InvalidInput, bind("..", "octocat/enclave"))
            assertEquals(
                CacEnvironmentResult.Invalid(listOf(CacEnvironmentValidationError.INVALID_REPO_SLUG)),
                bind("octocat-enclave", "not a slug"),
            )
            assertEquals(
                CacEnvironmentResult.Invalid(listOf(CacEnvironmentValidationError.INVALID_REPO_SLUG)),
                bind("octocat-enclave", "  "),
            )
        }

    @Test
    fun `bind maps remote failure and repo mismatch to RemoteFailure`() =
        runTest {
            val failing = FakeCacEnvironmentManagementPort().apply { remoteError = CacRemoteException.Unreachable() }
            assertTrue(BindCacEnvironmentRepoUseCase(failing)("e", "o/r") is CacEnvironmentResult.RemoteFailure)

            val port = FakeCacEnvironmentManagementPort()
            val bind = BindCacEnvironmentRepoUseCase(port)
            bind("bound-env", "octocat/one")
            assertTrue(bind("bound-env", "octocat/two") is CacEnvironmentResult.RemoteFailure)
            assertEquals("octocat/one", port.listEnvironments().single().repoSlug)
        }

    @Test
    fun `listEnvironmentBranches validates input and returns seeded branches`() =
        runTest {
            val port = FakeCacEnvironmentManagementPort()
            val expected =
                CacEnvironmentBranchList(
                    environment = "enclave",
                    repo = "shippopotamuslabs/enclave",
                    defaultBranch = "main",
                    branches = listOf(CacBranchSummary(name = "main", sha = "1234567890", isProtected = true)),
                )
            port.branchesByEnvironment["enclave"] = expected
            val useCase = ListCacEnvironmentBranchesUseCase(port)

            assertEquals(CacEnvironmentResult.InvalidInput, useCase("  "))
            assertEquals(CacEnvironmentResult.InvalidInput, useCase(".."))
            assertEquals(CacEnvironmentResult.Success(expected), useCase(" enclave "))

            port.listBranchesFailure = CacRemoteException.Unreachable()
            assertTrue(useCase("enclave") is CacEnvironmentResult.RemoteFailure)
        }

    @Test
    fun `listSessionCheckpoints forwards trimmed filters and maps failures`() =
        runTest {
            val sessionPort = FakeCacSessionPort()
            val checkpoint =
                CacSessionCheckpoint(
                    checkpointId = "cp-1",
                    environment = "enclave",
                    branch = "feat/demo",
                    takenAt = "2027-01-02T05:00:00Z",
                    expiresAt = "2027-02-01T05:00:00Z",
                )
            sessionPort.checkpoints = listOf(checkpoint)
            val useCase = ListCacSessionCheckpointsUseCase(sessionPort)

            val result = useCase(environment = " enclave ", branch = "  ")
            assertTrue(result.isSuccess)
            assertEquals(listOf(checkpoint), result.getOrNull())
            assertEquals("enclave", sessionPort.lastListCheckpointsEnvironment)
            assertEquals(null, sessionPort.lastListCheckpointsBranch)

            sessionPort.listSessionCheckpointsFailure = CacRemoteException.Unreachable()
            assertTrue(useCase(environment = "enclave").isFailure)

            // Generic failures propagate instead of becoming Result failures (ENC-1494).
            sessionPort.listSessionCheckpointsFailure = null
            sessionPort.listSessionCheckpointsThrowable = IllegalStateException("boom")
            var propagated: Throwable? = null
            try {
                useCase(environment = "enclave")
            } catch (error: IllegalStateException) {
                propagated = error
            }
            assertEquals("boom", propagated?.message)
        }
}
