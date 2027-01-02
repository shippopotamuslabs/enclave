package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.OfficeDocumentRenderResult
import com.browntowndev.enclave.core.testing.FakeLibraryBlobUploadSyncPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeLibraryOfficeRenderPort
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RenderLibraryOfficeDocumentUseCaseTest {
    private val itemPort = FakeLibraryItemPort()
    private val blobPort = FakeLibraryBlobUploadSyncPort()
    private val officeRenderPort = FakeLibraryOfficeRenderPort()
    private val useCase = RenderLibraryOfficeDocumentUseCase(itemPort, blobPort, officeRenderPort)

    @Test
    fun `missing item returns null without invoking renderer`() =
        runTest {
            assertNull(useCase("missing"))
            assertTrue(officeRenderPort.requests.isEmpty())
        }

    @Test
    fun `blank localUri returns null without invoking renderer`() =
        runTest {
            itemPort.seed(officeItem(id = "blank", localUri = ""))

            assertNull(useCase("blank"))
            assertTrue(officeRenderPort.requests.isEmpty())
        }

    @Test
    fun `missing local bytes returns null without invoking renderer`() =
        runTest {
            itemPort.seed(officeItem(id = "missing-bytes", localUri = "file:///gone.docx"))

            assertNull(useCase("missing-bytes"))
            assertTrue(officeRenderPort.requests.isEmpty())
        }

    @Test
    fun `valid item forwards exact bytes and mime type and returns renderer outcome`() =
        runTest {
            val payload = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
            val expected = OfficeDocumentRenderResult.Rendered("<!DOCTYPE html><html><body>Hello</body></html>")
            itemPort.seed(officeItem(id = "docx-1", localUri = "file:///spec.docx"))
            blobPort.localFiles["file:///spec.docx"] = payload
            officeRenderPort.result = expected

            val actual = useCase("docx-1")

            assertEquals(expected, actual)
            val request = officeRenderPort.requests.single()
            assertTrue(request.bytes.contentEquals(payload))
            assertEquals(MimeType.WORD.value, request.mimeType)
        }

    @Test
    fun `cancellation exception from renderer propagates`() =
        runTest {
            itemPort.seed(officeItem(id = "docx-cancel", localUri = "file:///cancel.docx"))
            blobPort.localFiles["file:///cancel.docx"] = byteArrayOf(1, 2, 3)
            officeRenderPort.failure = CancellationException("cancelled")

            val thrown =
                try {
                    useCase("docx-cancel")
                    null
                } catch (e: CancellationException) {
                    e
                }
            assertTrue(thrown is CancellationException)
        }

    private fun officeItem(
        id: String,
        localUri: String,
    ): LibraryItem =
        LibraryItem(
            id = id,
            title = "Quarterly Report.docx",
            mimeType = MimeType.WORD.value,
            segment = LibrarySegment.DOCUMENTS,
            createdAt = 1L,
            modifiedAt = 2L,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, sessionId = "session-1"),
            localUri = localUri,
        )
}
