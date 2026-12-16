package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.core.testing.FakeEmbeddingRegenerationEnqueuePort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ResumePendingIndexingUseCaseTest {
    @Test
    fun `invoke delegates to embeddingRegenerationEnqueuePort resume`() =
        runTest {
            val enqueuePort = FakeEmbeddingRegenerationEnqueuePort()
            val useCase = ResumePendingIndexingUseCase(enqueuePort)

            useCase()

            assertEquals(1, enqueuePort.resumeCount)
            assertEquals(0, enqueuePort.enqueueCount)
        }
}
