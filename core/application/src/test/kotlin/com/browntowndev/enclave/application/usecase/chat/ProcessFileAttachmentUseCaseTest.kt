package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.media.FileAttachmentMetadata
import com.browntowndev.enclave.core.testing.FakeFileAttachmentPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ProcessFileAttachmentUseCaseTest {
    private val fileAttachmentPort = FakeFileAttachmentPort()
    private lateinit var useCase: ProcessFileAttachmentUseCase

    @BeforeEach
    fun setUp() {
        useCase = ProcessFileAttachmentUseCase(fileAttachmentPort)
    }

    @Test
    fun `invoke calls readFileContent on port for plain text`() =
        runTest {
            val uri = "content://test"
            val metadata = FileAttachmentMetadata("test.txt", "text/plain", "content")
            fileAttachmentPort.metadataByUri[uri] = metadata

            val result = useCase(uri)

            assertEquals(metadata, result)
            assertEquals(listOf(uri), fileAttachmentPort.readFileContentCalls)
        }

    @Test
    fun `invoke returns port metadata for PDF without extraction`() =
        runTest {
            val uri = "content://test.pdf"
            val metadata = FileAttachmentMetadata("test.pdf", "application/pdf", "BASE64:...")
            fileAttachmentPort.metadataByUri[uri] = metadata

            val result = useCase(uri)

            assertEquals(metadata, result)
            assertEquals(listOf(uri), fileAttachmentPort.readFileContentCalls)
        }
}
