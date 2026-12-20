package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class GetCacEffectiveEndpointUrlUseCaseTest {
    @Test
    fun `returns the effective endpoint url`() =
        runTest {
            val useCase =
                GetCacEffectiveEndpointUrlUseCase(
                    FakeCacEffectiveEndpointPort(endpointUrl = "https://gateway.example.com/cacGateway"),
                )

            assertEquals("https://gateway.example.com/cacGateway", useCase())
        }

    @Test
    fun `returns null when no endpoint can be resolved`() =
        runTest {
            val useCase = GetCacEffectiveEndpointUrlUseCase(FakeCacEffectiveEndpointPort())

            assertNull(useCase())
        }
}
