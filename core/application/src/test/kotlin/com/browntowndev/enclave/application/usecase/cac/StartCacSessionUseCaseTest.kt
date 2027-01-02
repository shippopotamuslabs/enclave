package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.domain.model.cac.CacCreateSessionRequest
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class StartCacSessionUseCaseTest {
    @Test
    fun `entitled users start a session`() =
        runTest {
            val lifecycle = FakeCacSessionLifecyclePort()
            val useCase =
                StartCacSessionUseCase(
                    lifecycle,
                    FakeEntitlementPort(EntitlementState.Entitled()),
                )

            val context =
                com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext("item-1", "{}", null)
            useCase(
                "chat-1",
                CacCreateSessionRequest(environment = "stratum", project = "enclave"),
                livingDocumentContext = context,
            )

            assertTrue(lifecycle.calls.contains("createAndBind:chat-1"))
            assertEquals(context, lifecycle.lastLivingDocumentContext)
        }

    @Test
    fun `signed-out users cannot start a session`() =
        runTest {
            assertStartBlocked(EntitlementState.SignedOut)
        }

    @Test
    fun `unentitled users cannot start a session`() =
        runTest {
            assertStartBlocked(EntitlementState.NotEntitled)
        }

    @Test
    fun `unknown entitlement cannot start a session`() =
        runTest {
            assertStartBlocked(EntitlementState.Checking)
        }

    private suspend fun assertStartBlocked(state: EntitlementState) {
        val lifecycle = FakeCacSessionLifecyclePort()
        val useCase = StartCacSessionUseCase(lifecycle, FakeEntitlementPort(state))

        val error =
            assertThrows<CacRemoteException.NotConfigured> {
                useCase("chat-1", CacCreateSessionRequest(environment = "stratum", project = "enclave"))
            }

        assertEquals(CacRemoteException.NotConfigured, error)
        assertTrue(lifecycle.calls.none { it.startsWith("createAndBind") })
    }
}
