package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacConnectionTestRequest
import com.browntowndev.enclave.application.port.cac.CacConnectionTesterPort
import com.browntowndev.enclave.core.testing.FakeCacConnectionTesterPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ListCacEnvironmentsUseCaseTest {
    private val testerPort = FakeCacConnectionTesterPort()
    private val useCase = ListCacEnvironmentsUseCase(testerPort)

    @Test
    fun `success passes through with an empty (stored-config) request`() =
        runTest {
            testerPort.nextResult =
                CacConnectionTestResult.Success(
                    environments = listOf(CacEnvironmentInfo(name = "stratum", status = CacEnvironmentStatus.PUBLISHED)),
                )

            val result = useCase()

            assertEquals(testerPort.nextResult, result)
            assertEquals(listOf(CacConnectionTestRequest()), testerPort.requests)
        }

    @Test
    fun `typed failure passes through`() =
        runTest {
            testerPort.nextResult = CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNREACHABLE)

            assertEquals(testerPort.nextResult, useCase())
        }

    @Test
    fun `escaping transport failure maps onto its diagnostic`() =
        runTest {
            val throwing =
                ListCacEnvironmentsUseCase(
                    object : CacConnectionTesterPort {
                        override suspend fun testConnection(request: CacConnectionTestRequest): CacConnectionTestResult =
                            throw CacRemoteException.Unreachable()
                    },
                )

            assertEquals(CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNREACHABLE), throwing())
        }
}
