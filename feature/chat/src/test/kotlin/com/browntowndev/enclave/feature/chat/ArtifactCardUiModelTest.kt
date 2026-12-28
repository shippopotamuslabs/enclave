package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ArtifactCardUiModelTest {
    @Test
    fun `artifact request with preview maps badge, library link, and preview uri`() {
        val card =
            ArtifactGenerationRequest(
                artifactId = "a1",
                targetFormat = MimeType.PDF,
                title = "Quarterly Plan",
                content = "{}",
                previewUri = "file:///data/preview_a1.png",
                mimeType = "application/pdf",
            ).toArtifactCardUiModel()

        assertEquals("PDF", card.badgeLabel)
        assertEquals("PDF • Library", card.subtitle)
        assertEquals("Open in Library", card.ctaLabel)
        assertEquals("a1", card.libraryItemId)
        assertEquals("file:///data/preview_a1.png", card.previewUri)
        assertEquals("application/pdf", card.mimeType)
    }

    @Test
    fun `artifact request without stored mime falls back to target format`() {
        val card =
            ArtifactGenerationRequest(
                artifactId = "a2",
                targetFormat = MimeType.WORD,
                title = "Memo",
                content = "{}",
                extractedText = "Memo excerpt text.",
            ).toArtifactCardUiModel()

        assertEquals("DOCX", card.badgeLabel)
        assertEquals("DOCX • Library", card.subtitle)
        assertEquals("Memo excerpt text.", card.excerpt)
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
