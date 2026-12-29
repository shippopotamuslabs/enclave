package com.browntowndev.enclave.domain.model.library

import com.browntowndev.enclave.domain.model.artifact.MimeType
import java.util.Locale

/** How the ingest preview pipeline produces the preview asset for one item. */
/** Text preview family for mini-page rendering (ENC-1281). */
enum class LibraryTextFamily {
    MARKDOWN,
    PLAIN,
    CSV,
    JSON,
    OTHER,
}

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
 * Office types take [LibraryPreviewKind.TYPE_TILE] unless a paired
 * `*.preview.pdf` sidecar is present or the item is a docgen-generated
 * Office document, whose stored `documentJson` PDF rendition is the
 * preview source (ENC-1278).
 */
object LibraryPreviewPolicy {
    const val LEGACY_EXCERPT_REGEN_MIN_CHARS: Int = 120
    const val MAX_PREVIEW_LINES_CHARS: Int = 600
    const val MAX_PREVIEW_LINES: Int = 8

    /**
     * Stamp inside current preview asset file names (ENC-1280): previews
     * rendered before the square-size targets lack it and regenerate
     * lazily on next ingest, edit, or detail open. Bump when renderer
     * targets change again; the file naming site mirrors this token.
     */
    const val PREVIEW_ASSET_VERSION_TOKEN: String = "_v2_"

    /** True when [item]'s stored preview asset carries the current renderer stamp. */
    fun hasCurrentPreviewAsset(item: LibraryItem): Boolean =
        item.previewUri?.contains(PREVIEW_ASSET_VERSION_TOKEN) == true

    private val textMimeTypes: Set<String> =
        setOf(
            MimeType.PLAIN_TEXT.value,
            MimeType.MARKDOWN.value,
            "text/csv",
            "application/json",
        )

    private val officeBadgeLabels: Map<String, String> =
        mapOf(
            MimeType.WORD.value to "DOCX",
            "application/msword" to "DOCX",
            MimeType.EXCEL.value to "XLSX",
            "application/vnd.ms-excel" to "XLSX",
            MimeType.POWERPOINT.value to "PPTX",
            "application/vnd.ms-powerpoint" to "PPTX",
        )

    private val officeMimeTypes: Set<String> = officeBadgeLabels.keys

    /**
     * True when [item] is a docgen-generated Office document whose stored
     * `documentJson` can render the PDF-twin preview (ENC-1278). Foreign
     * Office files (CAC, imports) keep the type tile without a sidecar.
     */
    fun needsDocumentJsonPdfPreview(item: LibraryItem): Boolean {
        if (item.provenance.sourceKind != LibrarySourceKind.DOCGEN) return false
        if (item.documentJson.isNullOrBlank()) return false
        return item.mimeType.lowercase(Locale.ROOT) in officeMimeTypes
    }

    /**
     * True when this preview kind letterboxes whole in a square card
     * (ENC-1277): PDF and HTML page previews fit; fills center-crop.
     */
    fun hasFitPreviewKind(
        mimeType: String,
        sourceKind: LibrarySourceKind,
        hasDocumentJson: Boolean,
    ): Boolean {
        val kind = kindForMimeType(mimeType)
        if (kind == LibraryPreviewKind.PDF_PAGE || kind == LibraryPreviewKind.HTML_SNAPSHOT) return true
        return sourceKind == LibrarySourceKind.DOCGEN && hasDocumentJson &&
            mimeType.lowercase(Locale.ROOT) in officeMimeTypes
    }

    fun kindFor(
        item: LibraryItem,
        hasSidecarPreview: Boolean,
    ): LibraryPreviewKind {
        // A paired `*.preview.pdf` sidecar renders page 1 whatever the primary
        // type is (the Office CAC path ships one beside every Office file).
        if (hasSidecarPreview) return LibraryPreviewKind.PDF_PAGE
        if (needsDocumentJsonPdfPreview(item)) return LibraryPreviewKind.PDF_PAGE
        return kindForMimeType(item.mimeType)
    }

    /** MIME-only preview kind (tile icons); sidecar and docgen twins excluded. */
    /** Typed text family for [mimeType] (ENC-1281); OTHER for non-text types. */
    fun textFamilyForMimeType(mimeType: String): LibraryTextFamily {
        val normalized = mimeType.lowercase(Locale.ROOT)
        return when (normalized) {
            MimeType.MARKDOWN.value -> LibraryTextFamily.MARKDOWN
            MimeType.PLAIN_TEXT.value -> LibraryTextFamily.PLAIN
            "text/csv" -> LibraryTextFamily.CSV
            "application/json" -> LibraryTextFamily.JSON
            else -> LibraryTextFamily.OTHER
        }
    }

    fun kindForMimeType(mimeType: String): LibraryPreviewKind {
        val normalized = mimeType.lowercase(Locale.ROOT)
        return when {
            normalized.startsWith("image/") -> LibraryPreviewKind.IMAGE_THUMBNAIL
            normalized.startsWith("video/") -> LibraryPreviewKind.VIDEO_FRAME
            LibraryMimeResolver.documentFormatFor(mimeType, isInteractiveHtml = false) == LibraryDocumentFormat.PDF ->
                LibraryPreviewKind.PDF_PAGE
            LibraryMimeResolver.documentFormatFor(mimeType, isInteractiveHtml = false) == LibraryDocumentFormat.HTML ->
                LibraryPreviewKind.HTML_SNAPSHOT
            normalized in textMimeTypes -> LibraryPreviewKind.TEXT_EXCERPT
            else -> LibraryPreviewKind.TYPE_TILE
        }
    }

    private val badgeLabels: Map<String, String> =
        officeBadgeLabels +
            mapOf(
                MimeType.PDF.value to "PDF",
                "text/html" to "HTML",
                "application/xhtml+xml" to "HTML",
                MimeType.MARKDOWN.value to "MD",
                MimeType.PLAIN_TEXT.value to "TXT",
                "text/csv" to "CSV",
                "application/json" to "JSON",
            )

    fun badgeLabelFor(mimeType: String): String {
        val normalized = mimeType.lowercase(Locale.ROOT)
        return badgeLabels[normalized]
            ?: when {
                normalized.startsWith("image/") -> "IMG"
                normalized.startsWith("video/") -> "VID"
                normalized.startsWith("audio/") -> "AUD"
                else -> "FILE"
            }
    }


    /**
     * Keeps the first [MAX_PREVIEW_LINES] lines of [text] (at most
     * [MAX_PREVIEW_LINES_CHARS] characters) for the text-family mini-page
     * previews (ENC-1281), or null when nothing readable remains. Markdown
     * heading markers and inline link targets are stripped per line;
     * leading indentation is preserved so JSON and code keep their shape.
     * Truncation never splits a surrogate pair.
     */
    fun previewLinesFromText(
        text: String,
        markdown: Boolean,
    ): String? {
        val mapped =
            text
                .lineSequence()
                .map { line -> if (markdown) markdownLinkStrip(line).trimEnd() else line.trimEnd() }
                .dropWhile { it.isBlank() }
        val lines =
            if (markdown) {
                collapseBlankRuns(mapped).take(MAX_PREVIEW_LINES)
            } else {
                mapped.filter { it.isNotBlank() }.take(MAX_PREVIEW_LINES)
            }.toList()
        if (lines.all { it.isBlank() }) return null
        val joined = lines.joinToString(separator = "\n").trimEnd()
        if (joined.isBlank()) return null
        return truncateOnCodePointBoundary(joined, MAX_PREVIEW_LINES_CHARS).trimEnd()
    }

    /**
     * True for pre-ENC-1281 collapsed single-line excerpts long enough to
     * have lost real line structure; short ones render acceptably as-is.
     */
    fun excerptNeedsRegeneration(excerpt: String?): Boolean =
        excerpt != null && !excerpt.contains('\n') && excerpt.length > LEGACY_EXCERPT_REGEN_MIN_CHARS



}

/** Collapses consecutive blank runs to one blank line (ENC-1281 extraction). */
private fun collapseBlankRuns(lines: Sequence<String>): Sequence<String> {
    val out = mutableListOf<String>()
    var previousBlank = true
    lines.take(LibraryPreviewPolicy.MAX_PREVIEW_LINES * 2).forEach { line ->
        val blank = line.isBlank()
        if (!(blank && previousBlank)) out += if (blank) "" else line
        previousBlank = blank
    }
    while (out.lastOrNull() == "") out.removeAt(out.lastIndex)
    return out.asSequence()
}

private fun truncateOnCodePointBoundary(
    text: String,
    maxChars: Int,
    ): String {
    if (text.length <= maxChars) return text
    var end = maxChars
    if (end > 0 && text[end - 1].isHighSurrogate()) end -= 1
    return text.substring(0, end)
}


private val MARKDOWN_LINK_PATTERN: Regex = Regex("""\[([^\]]*)]\([^)]*\)""")

private fun markdownLinkStrip(line: String): String {
    // Markdown mode joins prose: inline link targets go, heading markers
    // stay for the tile parser to interpret (ENC-1281 heading ownership).
    return MARKDOWN_LINK_PATTERN.replace(line, "$1")
}
