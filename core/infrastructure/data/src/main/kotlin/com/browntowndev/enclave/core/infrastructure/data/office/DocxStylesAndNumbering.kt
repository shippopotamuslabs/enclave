package com.browntowndev.enclave.core.infrastructure.data.office

import org.w3c.dom.Element

private const val MAX_STYLE_DEPTH: Int = 12

internal enum class DocxListKind {
    UNORDERED,
    ORDERED,
}

internal data class RawDocxStyle(
    val basedOn: String?,
    val headingLevel: Int?,
)

/** Parsed DOCX style hierarchy used to map `w:pStyle` values to semantic heading levels (1..6). */
internal class DocxStyleMap(
    private val styles: Map<String, RawDocxStyle>,
) {
    fun headingLevelFor(styleId: String?): Int? {
        if (styleId.isNullOrBlank()) return null
        val visited = mutableSetOf<String>()
        var currentId: String? = styleId
        var depth = 0
        while (currentId != null && depth < MAX_STYLE_DEPTH && visited.add(currentId)) {
            headingLevelFromName(currentId)?.let { return it }
            val style = styles[currentId] ?: return null
            style.headingLevel?.let { return it }
            currentId = style.basedOn
            depth += 1
        }
        return null
    }
}

/** Parsed DOCX numbering definitions mapping `(numId, ilvl)` to ordered vs unordered lists. */
internal class DocxNumberingMap(
    private val numToAbstract: Map<String, String>,
    private val abstractFormats: Map<String, Map<Int, DocxListKind>>,
) {
    fun listKindFor(
        numId: String,
        level: Int,
    ): DocxListKind {
        val abstractId = numToAbstract[numId] ?: return DocxListKind.UNORDERED
        return abstractFormats[abstractId]?.get(level) ?: DocxListKind.UNORDERED
    }
}

internal fun parseDocxStyles(bytes: ByteArray?): DocxStyleMap {
    if (bytes == null) return DocxStyleMap(emptyMap())
    val doc = parseXmlDocument(bytes) ?: return DocxStyleMap(emptyMap())
    val styles = linkedMapOf<String, RawDocxStyle>()
    childElements(doc.documentElement, "style").forEach { styleEl ->
        val id = styleEl.attrValue("styleId") ?: return@forEach
        val basedOn = firstChildElement(styleEl, "basedOn")?.attrValue("val")
        val nameVal = firstChildElement(styleEl, "name")?.attrValue("val")
        val outlineVal =
            firstChildElement(styleEl, "pPr")
                ?.let { firstChildElement(it, "outlineLvl") }
                ?.attrValue("val")
                ?.toIntOrNull()
        val heading =
            headingLevelFromName(nameVal)
                ?: outlineVal?.takeIf { it in 0..5 }?.plus(1)
        styles[id] = RawDocxStyle(basedOn = basedOn, headingLevel = heading)
    }
    return DocxStyleMap(styles)
}

internal fun parseDocxNumbering(bytes: ByteArray?): DocxNumberingMap {
    if (bytes == null) return DocxNumberingMap(emptyMap(), emptyMap())
    val doc = parseXmlDocument(bytes) ?: return DocxNumberingMap(emptyMap(), emptyMap())
    val abstractFormats = linkedMapOf<String, Map<Int, DocxListKind>>()
    val numToAbstract = linkedMapOf<String, String>()
    childElements(doc.documentElement, "abstractNum").forEach { absEl ->
        val absId = absEl.attrValue("abstractNumId") ?: return@forEach
        val levels = linkedMapOf<Int, DocxListKind>()
        childElements(absEl, "lvl").forEach { lvlEl ->
            val level = lvlEl.attrValue("ilvl")?.toIntOrNull() ?: 0
            val fmt = firstChildElement(lvlEl, "numFmt")?.attrValue("val")?.lowercase()
            levels[level] = if (fmt == "bullet") DocxListKind.UNORDERED else DocxListKind.ORDERED
        }
        abstractFormats[absId] = levels
    }
    childElements(doc.documentElement, "num").forEach { numEl ->
        val numId = numEl.attrValue("numId") ?: return@forEach
        val absId = firstChildElement(numEl, "abstractNumId")?.attrValue("val") ?: return@forEach
        numToAbstract[numId] = absId
    }
    return DocxNumberingMap(numToAbstract, abstractFormats)
}

internal fun parseDocxFootnotes(bytes: ByteArray?): Map<String, String> {
    if (bytes == null) return emptyMap()
    val doc = parseXmlDocument(bytes) ?: return emptyMap()
    val footnotes = linkedMapOf<String, String>()
    childElements(doc.documentElement, "footnote").forEach { note ->
        val id = note.attrValue("id") ?: return@forEach
        val type = note.attrValue("type")?.lowercase()
        if (type == "separator" || type == "continuationseparator") return@forEach
        val text =
            childElements(note, "p")
                .joinToString(" ") { p ->
                    childElements(p, "r").joinToString("") { collectText(it, "t") }
                }.trim()
        if (text.isNotEmpty()) footnotes[id] = text
    }
    return footnotes
}

private fun headingLevelFromName(raw: String?): Int? {
    val normalized = raw?.trim()?.lowercase()?.replace(" ", "") ?: return null
    return when {
        normalized == "title" -> 1
        normalized == "subtitle" -> 2
        normalized.startsWith("heading") -> normalized.removePrefix("heading").toIntOrNull()?.takeIf { it in 1..6 }
        else -> null
    }
}
