package com.browntowndev.enclave.domain.model.library

/** How the ingest preview pipeline produces the preview asset for one item. */
enum class LibraryPreviewKind {
    IMAGE_THUMBNAIL,
    VIDEO_FRAME,
    PDF_PAGE,
    HTML_SNAPSHOT,
    TEXT_EXCERPT,
    TYPE_TILE,
}

/**
 * Pure preview decisions (ENC-1089): which renderer an ingest runs, the short
 * type label cards show, and the text excerpt extraction. The Android
 * renderers live behind `LibraryPreviewPort`; this policy only decides.
 */
object LibraryPreviewPolicy {
    const val MAX_EXCERPT_CHARS: Int = 280

    private val officeMimeTypes: Set<String> =
        setOf(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/msword",
            "application/vnd.ms-excel",
            "application/vnd.ms-powerpoint",
        )

    private val textMimeTypes: Set<String> =
        setOf(
            "text/plain",
            "text/markdown",
            "text/csv",
            "application/json",
        )

    fun kindFor(
        mimeType: String,
        hasSidecarPreview: Boolean,
    ): LibraryPreviewKind {
        // A paired `*.preview.pdf` sidecar renders page 1 whatever the primary
        // type is (the Office CAC path ships one beside every Office file).
        if (hasSidecarPreview) return LibraryPreviewKind.PDF_PAGE
        val normalized = mimeType.lowercase()
        return when {
            normalized.startsWith("image/") -> LibraryPreviewKind.IMAGE_THUMBNAIL
            normalized.startsWith("video/") -> LibraryPreviewKind.VIDEO_FRAME
            normalized == "application/pdf" -> LibraryPreviewKind.PDF_PAGE
            normalized == "text/html" || normalized == "application/xhtml+xml" -> LibraryPreviewKind.HTML_SNAPSHOT
            normalized in textMimeTypes -> LibraryPreviewKind.TEXT_EXCERPT
            normalized in officeMimeTypes -> LibraryPreviewKind.TYPE_TILE
            else -> LibraryPreviewKind.TYPE_TILE
        }
    }

    private val badgeLabels: Map<String, String> =
        mapOf(
            "application/pdf" to "PDF",
            "text/html" to "HTML",
            "application/xhtml+xml" to "HTML",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "DOCX",
            "application/msword" to "DOCX",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "XLSX",
            "application/vnd.ms-excel" to "XLSX",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "PPTX",
            "application/vnd.ms-powerpoint" to "PPTX",
            "text/markdown" to "MD",
            "text/plain" to "TXT",
            "text/csv" to "CSV",
            "application/json" to "JSON",
        )

    fun badgeLabelFor(mimeType: String): String {
        val normalized = mimeType.lowercase()
        return badgeLabels[normalized] ?: badgeLabelForFamily(normalized)
    }

    private fun badgeLabelForFamily(normalizedMimeType: String): String =
        when {
            normalizedMimeType.startsWith("image/") -> "IMG"
            normalizedMimeType.startsWith("video/") -> "VID"
            normalizedMimeType.startsWith("audio/") -> "AUD"
            else -> "FILE"
        }

    /**
     * Collapses [text] to one excerpt line of at most [MAX_EXCERPT_CHARS]
     * characters, or null when nothing readable remains. Markdown heading
     * markers and inline link targets are stripped so a Markdown excerpt
     * reads as prose.
     */
    fun excerptFromText(text: String): String? {
        val cleaned =
            text
                .lineSequence()
                .map { line -> stripMarkdownLine(line) }
                .joinToString(separator = " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        if (cleaned.isEmpty()) return null
        return cleaned.take(MAX_EXCERPT_CHARS).trim()
    }

    private val markdownLinkPattern: Regex = Regex("""\[([^\]]*)]\([^)]*\)""")

    private fun stripMarkdownLine(line: String): String {
        val withoutHeading = line.trimStart().trimStart('#').trimStart()
        return markdownLinkPattern.replace(withoutHeading, "$1")
    }
}
