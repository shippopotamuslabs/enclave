package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.artifact.StoredArtifactPreview
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ArtifactCardUiModelTest {
    @Test
    fun `stored artifact maps badge, library link, and preview uri`() {
        val card =
            ArtifactGenerationRequest(
                artifactId = "a1",
                targetFormat = MimeType.PDF,
                title = "Quarterly Plan",
                content = "{}",
                storedPreview =
                    StoredArtifactPreview(
                        mimeType = "application/pdf",
                        previewUri = "file:///data/preview_a1.png",
                    ),
            ).toArtifactCardUiModel(nowMillis = 1_700_000_000_000L)

        assertEquals("PDF", card.badgeLabel)
        assertEquals("PDF", card.metaLine)
        assertEquals("a1", card.libraryItemId)
        assertEquals("file:///data/preview_a1.png", card.previewUri)
        assertEquals("application/pdf", card.mimeType)
    }

    @Test
    fun `live artifact without stored preview stays unlinked`() {
        val card =
            ArtifactGenerationRequest(
                artifactId = "a2",
                targetFormat = MimeType.WORD,
                title = "Memo",
                content = "{}",
            ).toArtifactCardUiModel(nowMillis = 1_700_000_000_000L)

        assertEquals("DOCX", card.badgeLabel)
        assertEquals("DOCX", card.metaLine)
        assertNull(card.libraryItemId)
    }

    @Test
    fun `preview scale fits pages crops fills and office twins fit`() {
        val pdf =
            LibraryItem(
                id = "p1",
                title = "Report",
                mimeType = "application/pdf",
                segment = LibrarySegment.DOCUMENTS,
                createdAt = 1L,
                modifiedAt = 1L,
                provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC),
            ).toArtifactCardUiModel(nowMillis = 1L)
        assertEquals(androidx.compose.ui.layout.ContentScale.Fit, pdf.previewContentScale)

        val docgenOffice =
            LibraryItem(
                id = "p2",
                title = "Sheet",
                mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                segment = LibrarySegment.DOCUMENTS,
                createdAt = 1L,
                modifiedAt = 1L,
                provenance = LibraryProvenance(sourceKind = LibrarySourceKind.DOCGEN),
                documentJson = "{}",
            ).toArtifactCardUiModel(nowMillis = 1L)
        assertEquals(androidx.compose.ui.layout.ContentScale.Fit, docgenOffice.previewContentScale)

        val image =
            LibraryItem(
                id = "p3",
                title = "Photo",
                mimeType = "image/png",
                segment = LibrarySegment.MEDIA,
                createdAt = 1L,
                modifiedAt = 1L,
                provenance = LibraryProvenance(sourceKind = LibrarySourceKind.STUDIO_MEDIA),
            ).toArtifactCardUiModel(nowMillis = 1L)
        assertEquals(androidx.compose.ui.layout.ContentScale.Crop, image.previewContentScale)
    }

    @Test
    fun `stored artifact excerpt maps through`() {
        val card =
            ArtifactGenerationRequest(
                artifactId = "a3",
                targetFormat = MimeType.WORD,
                title = "Memo",
                content = "{}",
                storedPreview =
                    StoredArtifactPreview(
                        mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        extractedText = "Memo excerpt text.",
                    ),
            ).toArtifactCardUiModel(nowMillis = 1_700_000_000_000L)

        assertEquals("DOCX", card.badgeLabel)
        assertEquals("Memo excerpt text.", card.excerpt)
        assertEquals("a3", card.libraryItemId)
    }

    @Test
    fun `library item maps to the same card surface`() {
        val card =
            LibraryItem(
                id = "cac-1",
                title = "Sheet",
                mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                segment = LibrarySegment.DOCUMENTS,
                createdAt = 1_000L,
                modifiedAt = 1_000L,
                provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC),
                previewUri = "file:///data/preview_cac1.png",
            ).toArtifactCardUiModel(nowMillis = 1_700_000_000_000L)

        assertEquals("cac-1", card.artifactId)
        assertEquals("cac-1", card.libraryItemId)
        assertEquals("XLSX", card.badgeLabel)
        // Epoch 1000ms is Dec 31, 1969 in US zones and Jan 1, 1970 elsewhere.
        assertTrue(
            card.metaLine == "XLSX \u00B7 Edited Dec 31, 1969" ||
                card.metaLine == "XLSX \u00B7 Edited Jan 1, 1970",
            "unexpected metaLine: ${card.metaLine}",
        )
        assertEquals(androidx.compose.ui.layout.ContentScale.Crop, card.previewContentScale)
        assertEquals("file:///data/preview_cac1.png", card.previewUri)
    }
    @Test
    fun `deleted stored preview renders deleted card without link`() {
        val card =
            ArtifactGenerationRequest(
                artifactId = "a-del",
                targetFormat = MimeType.PDF,
                title = "Quarterly Plan",
                content = "{}",
                storedPreview =
                    StoredArtifactPreview(
                        mimeType = "application/pdf",
                        previewUri = "file:///data/preview_a-del.png",
                        deleted = true,
                    ),
            ).toArtifactCardUiModel(nowMillis = 1_700_000_000_000L)

        assertTrue(card.isDeleted)
        assertEquals("Deleted", card.metaLine)
        assertNull(card.libraryItemId)
        assertNull(card.previewUri)
    }

}
