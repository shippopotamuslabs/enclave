package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * ENC-1162 routing precedence: vaulted -> proxy BYOK branch; device key
 * -> direct (unchanged); neither + Provided assignment + signed-in ->
 * proxy Provided branch (unchanged); signed-out -> direct (unchanged).
 */
class ProvidedSearchRoutingTest {
    private fun providedPort(): FakeDefaultModelPort =
        FakeDefaultModelPort().apply {
            seed(
                DefaultModelAssignment.fromTarget(
                    ModelType.FAST,
                    DefaultModelTarget.Provided("catalog/model-1"),
                ),
            )
        }

    private suspend fun resolve(
        byokKeyPresent: Boolean = false,
        vaultCredentialId: String? = null,
        available: Boolean = true,
        withRepository: Boolean = true,
        withProvidedAssignment: Boolean = true,
    ): ProvidedSearchRoute =
        resolveProvidedSearchRoute(
            defaultModelPort = if (withProvidedAssignment) providedPort() else FakeDefaultModelPort(),
            modelType = ModelType.FAST,
            byokKeyPresent = byokKeyPresent,
            vaultCredentialId = vaultCredentialId,
            providedSearchRepository =
                if (withRepository) {
                    FakeProvidedSearchRepository().apply { this.available = available }
                } else {
                    null
                },
        )

    @Test
    fun `vaulted credential routes to the BYOK proxy branch`() =
        runTest {
            assertEquals(
                ProvidedSearchRoute.ProxyByok,
                resolve(vaultCredentialId = "cred-1"),
            )
            assertEquals(
                "cred-1",
                ProvidedSearchRoute.ProxyByok.byokCredentialId("cred-1"),
            )
        }

    @Test
    fun `vaulted wins over a Provided assignment and a device key flag`() =
        runTest {
            // Marker XOR device key in the alias slot: the marker id is
            // present, so the vault branch wins regardless of the
            // present-flag legacy rows may carry.
            assertEquals(
                ProvidedSearchRoute.ProxyByok,
                resolve(byokKeyPresent = true, vaultCredentialId = "cred-1"),
            )
        }

    @Test
    fun `device key without vault marker stays direct`() =
        runTest {
            assertEquals(
                ProvidedSearchRoute.Direct,
                resolve(byokKeyPresent = true),
            )
            assertNull(ProvidedSearchRoute.Direct.byokCredentialId("cred-1"))
        }

    @Test
    fun `no key and Provided assignment routes to the Provided branch`() =
        runTest {
            assertEquals(
                ProvidedSearchRoute.ProxyProvided,
                resolve(),
            )
            assertNull(ProvidedSearchRoute.ProxyProvided.byokCredentialId("cred-1"))
        }

    @Test
    fun `no key and BYOK chat assignment stays direct`() =
        runTest {
            assertEquals(
                ProvidedSearchRoute.Direct,
                resolve(withProvidedAssignment = false),
            )
        }

    @Test
    fun `signed-out never reaches the proxy`() =
        runTest {
            assertEquals(
                ProvidedSearchRoute.Direct,
                resolve(vaultCredentialId = "cred-1", available = false),
            )
            assertEquals(
                ProvidedSearchRoute.Direct,
                resolve(available = false),
            )
        }

    @Test
    fun `missing proxy repository stays direct even when vaulted`() =
        runTest {
            assertEquals(
                ProvidedSearchRoute.Direct,
                resolve(vaultCredentialId = "cred-1", withRepository = false),
            )
        }
}
