package com.browntowndev.enclave.domain.model.library

import com.browntowndev.enclave.domain.model.artifact.MimeType

object LibraryMimeResolver {
    fun mimeTypeForMediaType(mediaType: String): String =
        when (mediaType.uppercase()) {
            "VIDEO" -> "video/mp4"
            "MUSIC", "AUDIO" -> "audio/mpeg"
            else -> "image/png"
        }

    fun mimeTypeForArtifactFormat(format: MimeType?): String = (format ?: MimeType.PDF).value

    fun segmentForMimeType(mimeType: String): LibrarySegment {
        val normalized = mimeType.lowercase()
        return when {
            normalized.startsWith("image/") ||
                normalized.startsWith("video/") ||
                normalized.startsWith("audio/") -> LibrarySegment.MEDIA
            else -> LibrarySegment.DOCUMENTS
        }
    }
}
