package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.core.testing.FakeProvidedMonthlyUsagePort
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsage
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GetProvidedMonthlyUsageUseCaseTest {
    @Test
    fun `delegates to the port and returns its result`() =
        runBlocking {
            val expected =
                ProvidedMonthlyUsageResult.Success(
                    ProvidedMonthlyUsage(
                        periodKey = "m_2026-12",
                        planKey = "freeAccess",
                        allowanceMicroUsd = 50_000_000,
                        settledTokensMicroUsd = 12_500_000,
                        settledComputeMicroUsd = 3_250_000,
                        reservedTokensMicroUsd = 0,
                        reservedComputeMicroUsd = 750_000,
                        periodEndMillis = 1_798_761_600_000,
                    ),
                )
            val useCase = GetProvidedMonthlyUsageUseCase(FakeProvidedMonthlyUsagePort(result = expected))
            assertEquals(expected, useCase())
            assertEquals(33_500_000, (expected.usage).remainingMicroUsd)
        }

    @Test
    fun `signed out passes through distinctly`() =
        runBlocking {
            val useCase =
                GetProvidedMonthlyUsageUseCase(
                    FakeProvidedMonthlyUsagePort(result = ProvidedMonthlyUsageResult.SignedOut),
                )
            assertEquals(ProvidedMonthlyUsageResult.SignedOut, useCase())
        }
}
