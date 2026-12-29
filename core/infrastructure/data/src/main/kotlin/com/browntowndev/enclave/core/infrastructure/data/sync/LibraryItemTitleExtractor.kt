package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.application.port.repository.LibraryItemTitlePort
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [LibraryItemTitlePort] over raw file bytes (ENC-1091). Reads are
 * bounded: HTML/PDF scans decode at most [MAX_SCAN_BYTES] and ZIP entry
 * reads stop at the same cap, so a hostile or poison file cannot make
 * ingest read unbounded memory. Extraction failure returns null.
 */
@Singleton
class LibraryItemTitleExtractor
    @Inject
    constructor() : LibraryItemTitlePort {
        override fun titleFor(
            bytes: ByteArray,
            mimeType: String,
            fileName: String,
        ): String? {
            val normalizedMime = mimeType.lowercase(Locale.ROOT)
            val extension = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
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

        private fun boundedText(
            bytes: ByteArray,
            charset: java.nio.charset.Charset,
        ): String = bytes.copyOfRange(0, minOf(bytes.size, MAX_SCAN_BYTES)).toString(charset)

        private fun htmlTitle(bytes: ByteArray): String? {
            val text = boundedText(bytes, StandardCharsets.UTF_8)
            val raw = HTML_TITLE_PATTERN.find(text)?.groupValues?.getOrNull(1) ?: return null
            return cleanTitle(TAG_PATTERN.replace(raw, " "))
        }

        private fun pdfTitle(bytes: ByteArray): String? {
            val text = boundedText(bytes, StandardCharsets.ISO_8859_1)
            pdfLiteralTitle(text)?.let { literal ->
                cleanTitle(unescapePdfLiteral(literal))?.let { return it }
            }
            val hex = PDF_TITLE_HEX_PATTERN.find(text)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), "") ?: return null
            return cleanTitle(decodePdfHexTitle(hex))
        }

        private fun officeTitle(bytes: ByteArray): String? {
            val coreXml = readZipEntryText(bytes, "docProps/core.xml") ?: return null
            val raw = CORE_TITLE_PATTERN.find(coreXml)?.groupValues?.getOrNull(1) ?: return null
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
            var scanned = 0
            while (entry != null && scanned <= MAX_SCAN_BYTES) {
                if (entry.name == entryName) {
                    return readBounded(zip, MAX_SCAN_BYTES)?.toString(StandardCharsets.UTF_8)
                }
                scanned += skipEntry(zip)
                entry = zip.nextEntry
            }
            return null
        }

        private fun skipEntry(zip: ZipInputStream): Int {
            val scratch = ByteArray(SKIP_BUFFER_BYTES)
            var total = 0
            var read = zip.read(scratch)
            while (read >= 0 && total <= MAX_SCAN_BYTES) {
                total += read
                read = zip.read(scratch)
            }
            return total
        }

        private fun readBounded(
            zip: ZipInputStream,
            cap: Int,
        ): ByteArray? {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(SKIP_BUFFER_BYTES)
            var read = zip.read(buffer)
            while (read >= 0) {
                if (out.size() + read > cap) return null
                out.write(buffer, 0, read)
                read = zip.read(buffer)
            }
            return out.toByteArray()
        }

        private companion object {
            const val MAX_SCAN_BYTES: Int = 1_048_576
            const val SKIP_BUFFER_BYTES: Int = 8192
            val HTML_TITLE_PATTERN =
                Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val PDF_TITLE_HEX_PATTERN = Regex("""/Title\s*<([0-9A-Fa-f\s]+)>""")
            val CORE_TITLE_PATTERN =
                Regex("<dc:title[^>]*>(.*?)</dc:title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val TAG_PATTERN = Regex("<[^>]+>")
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
    // &amp; unescapes last so "&amp;lt;" stays the literal text "&lt;".
    val unescaped =
        raw
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("\uFEFF", "")
    val collapsed = unescaped.replace(Regex("\\s+"), " ").trim().trim('\u0000')
    if (collapsed.isBlank()) return null
    val cap = MAX_TITLE_CHARS
    return if (collapsed.length > cap) collapsed.substring(0, cap).trim() else collapsed
}

private const val MAX_TITLE_CHARS: Int = 200

private fun unescapePdfLiteral(inner: String): String {
    val out = StringBuilder(inner.length)
    var index = 0
    while (index < inner.length) {
        val ch = inner[index]
        if (ch == '\\' && index + 1 < inner.length) {
            index = appendPdfEscape(inner, index, out)
        } else {
            out.append(ch)
            index += 1
        }
    }
    return out.toString()
}

private fun appendPdfEscape(
    inner: String,
    index: Int,
    out: StringBuilder,
): Int {
    val next = inner[index + 1]
    if (next in '0'..'7') {
        var code = 0
        var cursor = index + 1
        var digits = 0
        while (cursor < inner.length && digits < 3 && inner[cursor] in '0'..'7') {
            code = code * 8 + (inner[cursor] - '0')
            cursor += 1
            digits += 1
        }
        out.append(code.toChar())
        return cursor
    }
    out.append(
        when (next) {
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            else -> next
        },
    )
    return index + 2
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

private fun pdfLiteralTitle(text: String): String? {
    val openIndex = pdfLiteralOpenIndex(text) ?: return null
    val out = StringBuilder()
    var scan = PdfLiteralScan(index = openIndex + 1, depth = 1)
    while (scan.depth > 0 && scan.index < text.length) {
        scan = stepPdfLiteral(text, scan, out)
    }
    return if (scan.depth == 0) out.toString() else null
}
