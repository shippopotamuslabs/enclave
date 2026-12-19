package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacEnvironmentManagementPort
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraftError
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacEnvironmentManagementUseCasesTest {
    @Test
    fun `save trims inputs and returns pending approval summary`() =
        runTest {
            val port = FakeCacEnvironmentManagementPort()
            val save = SaveCacEnvironmentUseCase(port)

            val result =
                save(
                    CacEnvironmentDraft(
                        name = "  enclave-dev  ",
                        repoSlug = " shippopotamuslabs/enclave ",
                        setupScript = "./gradlew --version",
                    ),
                )

            assertTrue(result is SaveCacEnvironmentResult.Saved)
            val saved = (result as SaveCacEnvironmentResult.Saved).summary
            assertEquals("enclave-dev", saved.name)
            assertEquals("shippopotamuslabs/enclave", saved.repoSlug)
            assertEquals(CacEnvironmentStatus.PENDING_APPROVAL, saved.status)
            assertEquals(1, port.savedDrafts.size)
        }

    @Test
    fun `invalid draft returns Invalid without calling port`() =
        runTest {
            val port = FakeCacEnvironmentManagementPort()
            val save = SaveCacEnvironmentUseCase(port)

            val result =
                save(
                    CacEnvironmentDraft(
                        name = "bad",
                        repoSlug = "invalid",
                        setupScript = "echo hi",
                    ),
                )

            assertEquals(SaveCacEnvironmentResult.Invalid(CacEnvironmentDraftError.INVALID_REPO_SLUG), result)
            assertTrue(port.savedDrafts.isEmpty())
        }

    @Test
    fun `get returns null for blank name and fetches saved summary otherwise`() =
        runTest {
            val port = FakeCacEnvironmentManagementPort()
            val save = SaveCacEnvironmentUseCase(port)
            val get = GetCacEnvironmentForApprovalUseCase(port)

            save(CacEnvironmentDraft(name = "env-1", repoSlug = "org/repo", setupScript = "true"))
            assertNull(get("  "))
            assertNotNull(get(" env-1 "))
        }

    @Test
    fun `approve enforces non-blank hash and transitions status to APPROVED`() =
        runTest {
            val port = FakeCacEnvironmentManagementPort()
            val save = SaveCacEnvironmentUseCase(port)
            val approve = ApproveCacEnvironmentUseCase(port)

            val saved =
                (
                    save(
                        CacEnvironmentDraft(name = "env-1", repoSlug = "org/repo", setupScript = "true"),
                    ) as SaveCacEnvironmentResult.Saved
                ).summary

            assertThrows(IllegalArgumentException::class.java) {
                kotlinx.coroutines.runBlocking { approve("env-1", "   ") }
            }

            val approved = approve("env-1", saved.scriptHash)
            assertEquals(CacEnvironmentStatus.APPROVED, approved.status)
            assertEquals(listOf("env-1" to saved.scriptHash), port.approvedCalls)
        }
}
