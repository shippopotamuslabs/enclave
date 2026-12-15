package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SetOptionalPackDecisionUseCaseTest {
    @Test
    fun `invoke persists CHOSEN, DECLINED, and NOT_CHOSEN decisions`() =
        runTest {
            val port = FakeOptionalPackDecisionPort()
            val useCase = SetOptionalPackDecisionUseCase(port)

            useCase("sdxl-t2i", OptionalPackDecision.DECLINED)
            assertEquals(OptionalPackDecision.DECLINED, port.getDecision("sdxl-t2i"))

            useCase("sdxl-t2i", OptionalPackDecision.CHOSEN)
            assertEquals(OptionalPackDecision.CHOSEN, port.getDecision("sdxl-t2i"))

            useCase("sdxl-t2i", OptionalPackDecision.NOT_CHOSEN)
            assertEquals(OptionalPackDecision.NOT_CHOSEN, port.getDecision("sdxl-t2i"))
        }
}
