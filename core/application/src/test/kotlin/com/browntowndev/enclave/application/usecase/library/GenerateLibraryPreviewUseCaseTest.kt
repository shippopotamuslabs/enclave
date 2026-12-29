package com.browntowndev.enclave.application.usecase.library

import com.browntowndev.enclave.application.port.repository.LibraryPreviewOutcome
import com.browntowndev.enclave.core.testing.FakeLibraryPreviewPort
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GenerateLibraryPreviewUseCaseTest {
    private val previewPort = FakeLibraryPreviewPort()
    private val useCase = GenerateLibraryPreviewUseCase(previewPort)

    @Test
    fun invoke_delegatesToPortOnce() =
        runTest {
            previewPort.outcome = LibraryPreviewOutcome.Asset("file:///previews/library_preview_d1.png")

            val outcome = useCase(item(id = "d1", mimeType = "application/pdf"))

            assertEquals(LibraryPreviewOutcome.Asset("file:///previews/library_preview_d1.png"), outcome)
            assertEquals(1, previewPort.requests.size)
            assertEquals("d1", previewPort.requests.single().item.id)
            assertNull(previewPort.requests.single().sidecarPreviewBytes)
        }

    @Test
    fun invoke_passesSidecarBytesThrough() =
        runTest {
            previewPort.outcome = LibraryPreviewOutcome.Asset("file:///previews/library_preview_d2.png")
            val sidecar = byteArrayOf(1, 2, 3)

            val outcome =
                useCase(
                    item(
                        id = "d2",
                        mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    ),
                    sidecarPreviewBytes = sidecar,
                )

            assertTrue(outcome is LibraryPreviewOutcome.Asset)
            assertTrue(sidecar.contentEquals(requireNotNull(previewPort.requests.single().sidecarPreviewBytes)))
        }

    @Test
    fun invoke_existingPreviewAssetSkipsPort() =
        runTest {
            val outcome =
                useCase(
                    item(
                        id = "d3",
                        mimeType = "application/pdf",
                        previewUri = "file:///previews/library_preview_v2_d3.png",
                    ),
                )

            assertEquals(LibraryPreviewOutcome.Asset("file:///previews/library_preview_v2_d3.png"), outcome)
            assertTrue(previewPort.requests.isEmpty())
        }

    @Test
    fun invoke_staleStampPreviewRegenerates() =
        runTest {
            previewPort.outcome = LibraryPreviewOutcome.Asset("file:///previews/library_preview_v2_d3.png")

            val outcome =
                useCase(
                    item(
                        id = "d3",
                        mimeType = "application/pdf",
                        previewUri = "file:///previews/library_preview_d3.png",
                    ),
                )

            assertEquals(LibraryPreviewOutcome.Asset("file:///previews/library_preview_v2_d3.png"), outcome)
            assertEquals(1, previewPort.requests.size)
        }

    @Test
    fun invoke_existingExcerptSkipsPortForTextKinds() =
        runTest {
            val outcome =
                useCase(
                    item(
                        id = "d4",
                        mimeType = "text/markdown",
                        extractedText = "Already stored excerpt.",
                    ),
                )

            assertEquals(LibraryPreviewOutcome.TextExcerpt("Already stored excerpt."), outcome)
            assertTrue(previewPort.requests.isEmpty())
        }

    @Test
    fun invoke_legacyLongSingleLineExcerptRegenerates() =
        runTest {
            val legacy = "word ".repeat(40).trim()
            previewPort.outcome = LibraryPreviewOutcome.TextExcerpt("fresh\nlines")
            val outcome =
                useCase(
                    item(
                        id = "d6",
                        mimeType = "text/markdown",
                        extractedText = legacy,
                    ),
                )

            assertEquals(1, previewPort.requests.size)
            assertTrue(useCase.needsPreviewBackfill(item(id = "d6", mimeType = "text/markdown", extractedText = legacy)))
            assertEquals(LibraryPreviewOutcome.TextExcerpt("fresh\nlines"), outcome)
        }

    @Test
    fun invoke_portFailureDegradesToTypeTile() =
        runTest {
            previewPort.failure = IllegalStateException("renderer exploded")

            val outcome = useCase(item(id = "d5", mimeType = "text/html"))

            assertEquals(LibraryPreviewOutcome.TypeTile, outcome)
        }

    private fun item(
        id: String,
        mimeType: String,
        previewUri: String? = null,
        extractedText: String? = null,
    ): LibraryItem =
        LibraryItem(
            id = id,
            title = "Item $id",
            mimeType = mimeType,
            segment = LibrarySegment.DOCUMENTS,
            createdAt = 1_000L,
            modifiedAt = 1_000L,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC),
            previewUri = previewUri,
            extractedText = extractedText,
        )
}
