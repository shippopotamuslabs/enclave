package com.browntowndev.enclave.core.infrastructure.data.repository

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * ENC-1162/1165 routing: vaulted marker + key-present flag → BYOK proxy
 * branch; everything else → Provided proxy branch. There is no Direct
 * route anymore — signed-out handling lives in the executors'
 * availability gate, not here.
 */
class ProvidedSearchRoutingTest {
    private fun resolve(
        byokKeyPresent: Boolean = false,
        vaultCredentialId: String? = null,
        withRepository: Boolean = true,
    ): ProvidedSearchRoute =
        resolveProvidedSearchRoute(
            byokKeyPresent = byokKeyPresent,
            vaultCredentialId = vaultCredentialId,
            providedSearchRepository = if (withRepository) FakeProvidedSearchRepository() else null,
        )

    @Test
    fun `vaulted credential routes to the BYOK proxy branch`() =
        runTest {
            assertEquals(
                ProvidedSearchRoute.ProxyByok,
                resolve(byokKeyPresent = true, vaultCredentialId = "cred-1"),
            )
            assertEquals(
                "cred-1",
                ProvidedSearchRoute.ProxyByok.byokCredentialId("cred-1"),
            )
        }

    @Test
    fun `vaulted marker without key-present flag falls back to Provided branch`() =
        runTest {
            // Cleared marker: the alias slot no longer holds a value, so a
            // stale vault id must not ride the BYOK branch.
            assertEquals(
                ProvidedSearchRoute.ProxyProvided,
                resolve(byokKeyPresent = false, vaultCredentialId = "cred-1"),
            )
        }

    @Test
    fun `blank vault credential falls back to Provided branch`() =
        runTest {
            assertEquals(
                ProvidedSearchRoute.ProxyProvided,
                resolve(byokKeyPresent = true, vaultCredentialId = " "),
            )
            assertNull(ProvidedSearchRoute.ProxyByok.byokCredentialId(" "))
            assertNull(ProvidedSearchRoute.ProxyProvided.byokCredentialId("cred-1"))
        }

    @Test
    fun `no vault marker routes to the Provided branch`() =
        runTest {
            assertEquals(
                ProvidedSearchRoute.ProxyProvided,
                resolve(byokKeyPresent = true),
            )
            assertEquals(
                ProvidedSearchRoute.ProxyProvided,
                resolve(),
            )
        }

    @Test
    fun `missing proxy repository still resolves Provided (executor gates availability)`() =
        runTest {
            assertEquals(
                ProvidedSearchRoute.ProxyProvided,
                resolve(byokKeyPresent = true, vaultCredentialId = "cred-1", withRepository = false),
            )
        }
}
