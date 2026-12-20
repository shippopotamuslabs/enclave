package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.repository.InMemoryPreferencesDataStore
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.security.MessageDigest

@DisplayName("CacEnvironmentManagementPortImpl")
class CacEnvironmentManagementPortImplTest {
    private val port = CacEnvironmentManagementPortImpl(InMemoryPreferencesDataStore())

    private val draft =
        CacEnvironmentDraft(
            name = "enclave-dev",
            repoSlug = "shippopotamuslabs/enclave",
            computeSpec = CacComputeSpec.Medium,
            setupScript = "./scripts/setup.sh",
        )

    @Test
    fun `save returns pending summary with sha256 script hash and full revision token`() =
        runTest {
            val summary = port.saveEnvironmentDraft(draft)

            assertEquals(CacEnvironmentStatus.PENDING_APPROVAL, summary.status)
            assertEquals(sha256Hex("./scripts/setup.sh"), summary.scriptHash)
            val expectedToken =
                sha256Hex(
                    listOf("enclave-dev", "shippopotamuslabs/enclave", "4", "8", summary.scriptHash)
                        .joinToString("\u0000"),
                )
            assertEquals(expectedToken, summary.revisionToken)
        }

    @Test
    fun `saved draft round trips through get including custom compute`() =
        runTest {
            val custom =
                draft.copy(
                    name = "custom-env",
                    computeSpec = CacComputeSpec.Custom(vcpu = 3, ramGb = 12),
                )
            val saved = port.saveEnvironmentDraft(custom)

            assertEquals(saved, port.getEnvironmentForApproval("custom-env"))
            assertNull(port.getEnvironmentForApproval("missing"))
        }

    @Test
    fun `approve with the reviewed token marks the environment approved`() =
        runTest {
            val saved = port.saveEnvironmentDraft(draft)

            val approved = port.approveEnvironment("enclave-dev", saved.revisionToken)

            assertEquals(CacEnvironmentStatus.APPROVED, approved.status)
            assertEquals(approved, port.getEnvironmentForApproval("enclave-dev"))
        }

    @Test
    fun `approve with a stale token or unknown name throws and changes nothing`() =
        runTest {
            val saved = port.saveEnvironmentDraft(draft)

            assertThrows<IllegalStateException> {
                port.approveEnvironment("enclave-dev", "stale-token")
            }
            assertThrows<IllegalStateException> {
                port.approveEnvironment("missing", saved.revisionToken)
            }
            assertEquals(CacEnvironmentStatus.PENDING_APPROVAL, port.getEnvironmentForApproval("enclave-dev")?.status)
        }

    @Test
    fun `saving again under the same name replaces the revision and its token`() =
        runTest {
            val first = port.saveEnvironmentDraft(draft)
            val second = port.saveEnvironmentDraft(draft.copy(setupScript = "./scripts/other.sh"))

            assertEquals(second, port.getEnvironmentForApproval("enclave-dev"))
            assertThrows<IllegalStateException> {
                port.approveEnvironment("enclave-dev", first.revisionToken)
            }
        }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
