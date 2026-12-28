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
            ).toArtifactCardUiModel()

        assertEquals("PDF", card.badgeLabel)
        assertEquals("PDF • Library", card.subtitle)
        assertEquals("Open in Library", card.ctaLabel)
        assertEquals("a1", card.libraryItemId)
        assertEquals("file:///data/preview_a1.png", card.previewUri)
        assertEquals("application/pdf", card.mimeType)
    }

    @Test
    fun `live artifact without stored preview stays unlinked with export cta`() {
        val card =
            ArtifactGenerationRequest(
                artifactId = "a2",
                targetFormat = MimeType.WORD,
                title = "Memo",
                content = "{}",
            ).toArtifactCardUiModel()

        assertEquals("DOCX", card.badgeLabel)
        assertEquals("DOCX • Generated", card.subtitle)
        assertEquals("Export", card.ctaLabel)
        assertNull(card.libraryItemId)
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
            ).toArtifactCardUiModel()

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
            ).toArtifactCardUiModel()

        assertEquals("cac-1", card.artifactId)
        assertEquals("cac-1", card.libraryItemId)
        assertEquals("XLSX", card.badgeLabel)
        assertEquals("XLSX • Library", card.subtitle)
        assertEquals("Open in Library", card.ctaLabel)
        assertEquals("file:///data/preview_cac1.png", card.previewUri)
    }
}
