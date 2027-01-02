package com.browntowndev.enclave.domain.model.library

import com.browntowndev.enclave.domain.model.artifact.MimeType
import java.util.Locale

/** Document body format the fullscreen viewer renders (ENC-1088, ENC-1486). */
enum class LibraryDocumentFormat {
    HTML,
    PDF,
    OFFICE,
    OTHER,
}

object LibraryMimeResolver {
    private val OFFICE_MIME_TYPES: Set<String> =
        setOf(
            MimeType.WORD.value,
            MimeType.EXCEL.value,
            MimeType.POWERPOINT.value,
            "application/vnd.ms-word.document.macroenabled.12",
            "application/vnd.ms-excel.sheet.macroenabled.12",
            "application/vnd.ms-powerpoint.presentation.macroenabled.12",
            "application/msword",
            "application/vnd.ms-excel",
            "application/vnd.ms-powerpoint",
        )

    fun mimeTypeForMediaType(mediaType: String): String =
        when (mediaType.uppercase()) {
            "VIDEO" -> "video/mp4"
            "MUSIC", "AUDIO" -> "audio/mpeg"
            else -> "image/png"
        }

    fun segmentForMimeType(mimeType: String): LibrarySegment {
        val normalized = mimeType.lowercase().substringBefore(';').trim()
        return when {
            normalized.startsWith("image/") ||
                normalized.startsWith("video/") ||
                normalized.startsWith("audio/") -> LibrarySegment.MEDIA
            else -> LibrarySegment.DOCUMENTS
        }
    }

    /**
     * Canonical HTML/PDF/Office classification shared by the preview policy and
     * the fullscreen viewer (ENC-1088, ENC-1486). An interactive-HTML item
     * always counts as HTML; otherwise the normalized MIME type decides.
     */
    fun documentFormatFor(
        mimeType: String,
        isInteractiveHtml: Boolean,
    ): LibraryDocumentFormat {
        if (isInteractiveHtml) return LibraryDocumentFormat.HTML
        val normalized = mimeType.lowercase(Locale.ROOT).substringBefore(';').trim()
        return when {
            normalized == "text/html" || normalized == "application/xhtml+xml" -> LibraryDocumentFormat.HTML
            normalized == MimeType.PDF.value -> LibraryDocumentFormat.PDF
            normalized in OFFICE_MIME_TYPES -> LibraryDocumentFormat.OFFICE
            else -> LibraryDocumentFormat.OTHER
        }
    }
}
