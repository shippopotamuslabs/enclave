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

    private val mimeTypeExtensions: Map<String, String> =
        mapOf(
            "application/pdf" to "pdf",
            "text/html" to "html",
            "application/xhtml+xml" to "html",
            "text/markdown" to "md",
            "text/plain" to "txt",
            "text/csv" to "csv",
            "application/json" to "json",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
            "image/png" to "png",
            "image/jpeg" to "jpg",
            "image/webp" to "webp",
            "image/gif" to "gif",
            "video/mp4" to "mp4",
            "video/webm" to "webm",
            "audio/mpeg" to "mp3",
            "audio/wav" to "wav",
            "audio/mp4" to "m4a",
        )

    fun extensionFor(
        mimeType: String,
        mediaType: String? = null,
    ): String = mimeTypeExtensions[mimeType.lowercase()] ?: extensionForMediaTypeFallback(mediaType)

    private fun extensionForMediaTypeFallback(mediaType: String?): String =
        when (mediaType?.uppercase()) {
            "VIDEO" -> "mp4"
            "MUSIC", "AUDIO" -> "mp3"
            "IMAGE" -> "png"
            else -> "bin"
        }
}
