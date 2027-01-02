package com.browntowndev.enclave.core.infrastructure.data.office

import org.w3c.dom.Document
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.StringReader
import java.util.Base64
import java.util.Locale
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException

internal const val MAX_ZIP_ENTRIES: Int = 2_000
internal const val MAX_ENTRY_BYTES: Int = 10 * 1024 * 1024
internal const val MAX_TOTAL_UNCOMPRESSED_BYTES: Int = 25 * 1024 * 1024
private const val MAX_SINGLE_IMAGE_BYTES: Int = 5 * 1024 * 1024
private const val MAX_TOTAL_IMAGE_BYTES: Int = 10 * 1024 * 1024
private const val COPY_BUFFER_BYTES: Int = 8_192

private val ZIP_MAGIC: ByteArray = byteArrayOf(0x50, 0x4B)
private val OLE2_MAGIC: ByteArray =
    byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
private val ENCRYPTED_PACKAGE_MARKER: ByteArray = "EncryptedPackage".toByteArray(Charsets.UTF_16LE)
private val FORBIDDEN_XML_DECL_PATTERN: Regex = Regex("<!\\s*(DOCTYPE|ENTITY)\\b", RegexOption.IGNORE_CASE)

private val ALLOWED_IMAGE_MIME_TYPES: Map<String, String> =
    mapOf(
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "bmp" to "image/bmp",
    )

/** Result of classifying and safely unpacking raw Office document bytes (ENC-1486). */
internal sealed interface OoxmlArchiveResult {
    data class Loaded(
        val entries: Map<String, ByteArray>,
    ) : OoxmlArchiveResult

    data object Ole2Encrypted : OoxmlArchiveResult

    data object Ole2Legacy : OoxmlArchiveResult

    data object Invalid : OoxmlArchiveResult
}

internal data class OoxmlRelationship(
    val id: String,
    val target: String,
    val type: String,
    val isExternal: Boolean,
)

internal class ImageBudget(
    private var remainingBytes: Int = MAX_TOTAL_IMAGE_BYTES,
) {
    fun tryConsume(byteCount: Int): Boolean {
        if (byteCount <= 0 || byteCount > MAX_SINGLE_IMAGE_BYTES || byteCount > remainingBytes) return false
        remainingBytes -= byteCount
        return true
    }
}

/** Validates magic bytes and unpacks an OOXML ZIP archive with zip-bomb and path-traversal caps. */
internal fun readOoxmlArchive(bytes: ByteArray): OoxmlArchiveResult {
    if (bytes.size >= OLE2_MAGIC.size && OLE2_MAGIC.indices.all { bytes[it] == OLE2_MAGIC[it] }) {
        return if (containsBytes(bytes, ENCRYPTED_PACKAGE_MARKER)) {
            OoxmlArchiveResult.Ole2Encrypted
        } else {
            OoxmlArchiveResult.Ole2Legacy
        }
    }
    if (bytes.size < ZIP_MAGIC.size || !ZIP_MAGIC.indices.all { bytes[it] == ZIP_MAGIC[it] }) {
        return OoxmlArchiveResult.Invalid
    }
    val entries = unpackZipEntries(bytes) ?: return OoxmlArchiveResult.Invalid
    return if (entries.isEmpty()) OoxmlArchiveResult.Invalid else OoxmlArchiveResult.Loaded(entries)
}

private fun unpackZipEntries(bytes: ByteArray): Map<String, ByteArray>? =
    try {
        ZipInputStream(ByteArrayInputStream(bytes)).use(::readAllZipEntries)
    } catch (_: ZipException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

private fun readAllZipEntries(zip: ZipInputStream): Map<String, ByteArray>? {
    val entries = linkedMapOf<String, ByteArray>()
    var totalBytes = 0
    var entry = zip.nextEntry
    while (entry != null) {
        if (entries.size >= MAX_ZIP_ENTRIES) return null
        val name = normalizeZipPath(entry.name)
        if (name == null && !entry.isDirectory) return null
        if (entry.name.replace('\\', '/').split('/').any { it == ".." }) return null
        if (!entry.isDirectory && name != null) {
            val data = readEntryBounded(zip, MAX_ENTRY_BYTES, MAX_TOTAL_UNCOMPRESSED_BYTES - totalBytes) ?: return null
            totalBytes += data.size
            entries[name] = data
        }
        zip.closeEntry()
        entry = zip.nextEntry
    }
    return entries
}

private fun readEntryBounded(
    zip: ZipInputStream,
    maxEntryBytes: Int,
    maxRemainingBytes: Int,
): ByteArray? {
    val cap = minOf(maxEntryBytes, maxRemainingBytes)
    if (cap < 0) return null
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(COPY_BUFFER_BYTES)
    var read = zip.read(buffer)
    while (read >= 0) {
        if (out.size() + read > cap) return null
        out.write(buffer, 0, read)
        read = zip.read(buffer)
    }
    return out.toByteArray()
}

private fun normalizeZipPath(rawName: String): String? {
    val normalized = rawName.replace('\\', '/').trimStart('/')
    if (normalized.isEmpty()) return null
    val segments = normalized.split('/')
    if (segments.any { it == ".." }) return null
    return segments.filter { it.isNotEmpty() && it != "." }.joinToString("/")
}

/**
 * Parses an XML entry into a DOM [Document] with unconditional XXE protection.
 * Checks UTF-8, UTF-16LE, and UTF-16BE decodings for `<!DOCTYPE` and `<!ENTITY`
 * before invoking the parser so protection does not depend on platform-specific
 * Xerces feature support or BOM encoding.
 */
internal fun parseXmlDocument(
    xmlBytes: ByteArray,
    factory: DocumentBuilderFactory = DocumentBuilderFactory.newInstance(),
): Document? {
    val hasForbiddenDecl =
        listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE).any { charset ->
            FORBIDDEN_XML_DECL_PATTERN.containsMatchIn(xmlBytes.toString(charset))
        }
    if (hasForbiddenDecl) return null
    return try {
        factory.isNamespaceAware = true
        try {
            factory.isExpandEntityReferences = false
        } catch (_: UnsupportedOperationException) {
            // Android's Harmony XML parser may reject optional JAXP entity flags.
        }
        try {
            factory.isXIncludeAware = false
        } catch (_: UnsupportedOperationException) {
            // Android's Harmony DocumentBuilderFactoryImpl does not implement setXIncludeAware.
        }
        listOf(
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
            "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
        ).forEach { (feature, value) ->
            try {
                factory.setFeature(feature, value)
            } catch (_: ParserConfigurationException) {
                // Unsupported Xerces feature on Android Harmony; DOCTYPE/ENTITY precheck still blocks XXE.
            } catch (_: UnsupportedOperationException) {
                // Unsupported Xerces feature on Android Harmony; DOCTYPE/ENTITY precheck still blocks XXE.
            }
        }
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        builder.parse(ByteArrayInputStream(xmlBytes))
    } catch (_: SAXException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: ParserConfigurationException) {
        null
    }
}

/** Parses an OOXML `.rels` XML part into a map keyed by relationship Id. */
internal fun parseRelationships(
    entries: Map<String, ByteArray>,
    relsPath: String,
): Map<String, OoxmlRelationship> {
    val bytes = entries[relsPath] ?: return emptyMap()
    val doc = parseXmlDocument(bytes) ?: return emptyMap()
    val result = linkedMapOf<String, OoxmlRelationship>()
    childElements(doc.documentElement, "Relationship").forEach { element ->
        val id = element.attrValue("Id").orEmpty()
        val target = element.attrValue("Target").orEmpty()
        if (id.isNotEmpty() && target.isNotEmpty()) {
            val isExternal = element.attrValue("TargetMode")?.equals("External", ignoreCase = true) == true
            result[id] = OoxmlRelationship(id = id, target = target, type = element.attrValue("Type").orEmpty(), isExternal = isExternal)
        }
    }
    return result
}

/** Resolves a relative OOXML relationship [target] against [baseDir] without escaping the archive root. */
internal fun resolveZipTarget(
    baseDir: String,
    target: String,
): String? {
    val cleaned = target.replace('\\', '/')
    val combined = if (cleaned.startsWith("/")) cleaned.trimStart('/') else "$baseDir/$cleaned"
    val stack = mutableListOf<String>()
    combined.split('/').forEach { segment ->
        when {
            segment.isEmpty() || segment == "." -> Unit
            segment == ".." -> {
                if (stack.isEmpty()) return null
                stack.removeAt(stack.lastIndex)
            }
            else -> stack += segment
        }
    }
    return if (stack.isEmpty()) null else stack.joinToString("/")
}

/** Encodes an allowlisted raster image entry as a `data:` URI; skips SVG and oversized entries. */
internal fun imageDataUri(
    entries: Map<String, ByteArray>,
    path: String,
    budget: ImageBudget,
): String? {
    val extension = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val mimeType = ALLOWED_IMAGE_MIME_TYPES[extension] ?: return null
    val bytes = entries[path] ?: return null
    if (!budget.tryConsume(bytes.size)) return null
    val encoded = Base64.getEncoder().encodeToString(bytes)
    return "data:$mimeType;base64,$encoded"
}

private fun containsBytes(
    haystack: ByteArray,
    needle: ByteArray,
): Boolean {
    if (needle.isEmpty() || haystack.size < needle.size) return false
    val limit = haystack.size - needle.size
    for (start in 0..limit) {
        var matched = true
        for (offset in needle.indices) {
            if (haystack[start + offset] != needle[offset]) {
                matched = false
                break
            }
        }
        if (matched) return true
    }
    return false
}
