package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ListCacEnvironmentsUseCaseTest {
    private val sessionPort = FakeCacSessionPort()
    private val useCase = ListCacEnvironmentsUseCase(sessionPort)

    @Test
    fun `success returns environments from the session port`() =
        runTest {
            sessionPort.environments =
                listOf(CacEnvironmentInfo(name = "stratum", status = CacEnvironmentStatus.PUBLISHED))

            val result = useCase()

            assertEquals(sessionPort.environments, result.getOrThrow())
            assertEquals(listOf("listEnvironments"), sessionPort.toolCalls)
        }

    @Test
    fun `typed failure returns the remote exception`() =
        runTest {
            sessionPort.listEnvironmentsFailure = CacRemoteException.Unreachable()

            val result = useCase()

            assertTrue(result.exceptionOrNull() is CacRemoteException.Unreachable)
        }

    @Test
    fun `signed-out gateway failure returns not configured`() =
        runTest {
            sessionPort.listEnvironmentsFailure = CacRemoteException.NotConfigured

            val result = useCase()

            assertTrue(result.exceptionOrNull() is CacRemoteException.NotConfigured)
        }
}
