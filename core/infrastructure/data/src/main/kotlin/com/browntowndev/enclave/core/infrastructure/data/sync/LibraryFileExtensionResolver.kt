package com.browntowndev.enclave.core.infrastructure.data.sync

/**
 * Maps MIME types to file extensions for local file writes.
 * Lives in `:core:infrastructure:data`: file naming is an infrastructure concern.
 */
object LibraryFileExtensionResolver {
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
