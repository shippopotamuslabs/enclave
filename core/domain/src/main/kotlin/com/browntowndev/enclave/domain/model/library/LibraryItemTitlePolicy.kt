package com.browntowndev.enclave.domain.model.library

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Titles come from the file, not the filename (ENC-1091): HTML `<title>`
 * for pages, `/Title` for PDFs, `dc:title` core properties for Office
 * packages. Returns null when the file carries no usable title; the
 * filename is the caller's fallback.
 */
object LibraryItemTitlePolicy {
    const val MAX_TITLE_CHARS: Int = 200

    private val htmlTitlePattern = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val pdfTitleHexPattern = Regex("""/Title\s*<([0-9A-Fa-f\s]+)>""")
    private val coreTitlePattern = Regex("<dc:title[^>]*>(.*?)</dc:title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val tagPattern = Regex("<[^>]+>")

    fun titleFor(
        bytes: ByteArray,
        mimeType: String,
        filename: String,
    ): String? {
        val normalizedMime = mimeType.lowercase(Locale.ROOT)
        val extension = filename.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            normalizedMime == "text/html" || extension == "html" || extension == "htm" -> htmlTitle(bytes)
            normalizedMime == "application/pdf" || extension == "pdf" -> pdfTitle(bytes)
            isOfficePackage(normalizedMime, extension) -> officeTitle(bytes)
            else -> null
        }
    }

    private fun isOfficePackage(
        mimeType: String,
        extension: String,
    ): Boolean =
        mimeType.contains("officedocument") ||
            extension in setOf("docx", "xlsx", "pptx", "docm", "xlsm", "pptm")

    private fun htmlTitle(bytes: ByteArray): String? {
        val text = bytes.toString(StandardCharsets.UTF_8)
        val raw = htmlTitlePattern.find(text)?.groupValues?.getOrNull(1) ?: return null
        return cleanTitle(tagPattern.replace(raw, " "))
    }

    private fun pdfTitle(bytes: ByteArray): String? {
        val text = bytes.toString(StandardCharsets.ISO_8859_1)
        pdfLiteralTitle(text)?.let { literal ->
            cleanTitle(unescapePdfLiteral(literal))?.let { return it }
        }
        val hex = pdfTitleHexPattern.find(text)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), "") ?: return null
        return cleanTitle(decodePdfHexTitle(hex))
    }

    private fun decodePdfHexTitle(hex: String): String {
        if (hex.length < 4 || hex.length % 2 != 0) return ""
        val raw = ByteArray(hex.length / 2)
        for (index in raw.indices) {
            raw[index] = hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
        val text =
            if (raw.size >= 2 && raw[0] == 0xFE.toByte() && raw[1] == 0xFF.toByte()) {
                String(raw, StandardCharsets.UTF_16BE)
            } else {
                String(raw, StandardCharsets.ISO_8859_1)
            }
        return text.trim().trim('\u0000')
    }

    /** Manual scan for a `/Title (...)` literal string (nested parens allowed). */
    private fun pdfLiteralTitle(text: String): String? {
        val openIndex = pdfLiteralOpenIndex(text) ?: return null
        val out = StringBuilder()
        var scan = PdfLiteralScan(index = openIndex + 1, depth = 1)
        while (scan.depth > 0 && scan.index < text.length) {
            scan = stepPdfLiteral(text, scan, out)
        }
        return if (scan.depth == 0) out.toString() else null
    }

    private fun officeTitle(bytes: ByteArray): String? {
        val coreXml = readZipEntryText(bytes, "docProps/core.xml") ?: return null
        val raw = coreTitlePattern.find(coreXml)?.groupValues?.getOrNull(1) ?: return null
        return cleanTitle(raw)
    }

    private fun readZipEntryText(
        bytes: ByteArray,
        entryName: String,
    ): String? =
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                findZipEntryText(zip, entryName)
            }
        } catch (_: Throwable) {
            null
        }

    private fun findZipEntryText(
        zip: ZipInputStream,
        entryName: String,
    ): String? {
        var entry = zip.nextEntry
        var found: String? = null
        while (entry != null && found == null) {
            if (entry.name == entryName) {
                found = zip.readBytes().toString(StandardCharsets.UTF_8)
            } else {
                zip.readBytes()
                entry = zip.nextEntry
            }
        }
        return found
    }


}

private data class PdfLiteralScan(
    val index: Int,
    val depth: Int,
)

private fun pdfLiteralOpenIndex(text: String): Int? {
    val marker = text.indexOf("/Title")
    if (marker < 0) return null
    var index = marker + "/Title".length
    while (index < text.length && text[index].isWhitespace()) index += 1
    return if (index < text.length && text[index] == '(') index else null
}

private fun stepPdfLiteral(
    text: String,
    scan: PdfLiteralScan,
    out: StringBuilder,
): PdfLiteralScan {
    val ch = text[scan.index]
    return when {
        ch == '\\' && scan.index + 1 < text.length -> {
            out.append(ch).append(text[scan.index + 1])
            scan.copy(index = scan.index + 2)
        }
        ch == '(' -> {
            out.append(ch)
            scan.copy(index = scan.index + 1, depth = scan.depth + 1)
        }
        ch == ')' -> {
            if (scan.depth > 1) out.append(ch)
            scan.copy(index = scan.index + 1, depth = scan.depth - 1)
        }
        else -> {
            out.append(ch)
            scan.copy(index = scan.index + 1)
        }
    }
}

private fun cleanTitle(raw: String): String? {
    val unescaped =
        raw
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
    val collapsed = unescaped.replace(Regex("\\s+"), " ").trim().trim('\u0000')
    if (collapsed.isBlank()) return null
    val cap = LibraryItemTitlePolicy.MAX_TITLE_CHARS
    return if (collapsed.length > cap) collapsed.substring(0, cap).trim() else collapsed
}

private fun unescapePdfLiteral(inner: String): String {
    val out = StringBuilder(inner.length)
    var index = 0
    while (index < inner.length) {
        val ch = inner[index]
        if (ch == '\\' && index + 1 < inner.length) {
            out.append(inner[index + 1])
            index += 2
        } else {
            out.append(ch)
            index += 1
        }
    }
    return out.toString()
}
