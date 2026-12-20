package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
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

            assertEquals(
                CacConnectionTestResult.Success(environments = sessionPort.environments),
                result,
            )
            assertEquals(listOf("listEnvironments"), sessionPort.toolCalls)
        }

    @Test
    fun `typed failure maps onto its diagnostic`() =
        runTest {
            sessionPort.listEnvironmentsFailure = CacRemoteException.Unreachable()

            assertEquals(CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNREACHABLE), useCase())
        }

    @Test
    fun `signed-out gateway failure maps to not configured`() =
        runTest {
            sessionPort.listEnvironmentsFailure = CacRemoteException.NotConfigured

            assertEquals(CacConnectionTestResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED), useCase())
        }
}
