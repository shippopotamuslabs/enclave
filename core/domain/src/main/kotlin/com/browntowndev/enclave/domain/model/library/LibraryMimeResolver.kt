package com.browntowndev.enclave.domain.model.library

import com.browntowndev.enclave.domain.model.artifact.MimeType
import java.util.Locale

/** Document body format the fullscreen viewer renders (ENC-1088). */
enum class LibraryDocumentFormat {
    HTML,
    PDF,
    OTHER,
}

object LibraryMimeResolver {
    fun mimeTypeForMediaType(mediaType: String): String =
        when (mediaType.uppercase()) {
            "VIDEO" -> "video/mp4"
            "MUSIC", "AUDIO" -> "audio/mpeg"
            else -> "image/png"
        }

    fun mimeTypeForArtifactFormat(format: MimeType?): String = (format ?: MimeType.PDF).value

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
     * Canonical HTML/PDF classification shared by the preview policy and the
     * fullscreen viewer (ENC-1088). An interactive-HTML item always counts
     * as HTML; otherwise the normalized MIME type decides.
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
            else -> LibraryDocumentFormat.OTHER
        }
    }
}
