package com.browntowndev.enclave.core.infrastructure.data.office

import org.w3c.dom.Element

private val HIGHLIGHT_CSS_MAP: Map<String, String> =
    mapOf(
        "yellow" to "#FEF08A",
        "green" to "#BBF7D0",
        "cyan" to "#A5F3FC",
        "magenta" to "#F5D0FE",
        "blue" to "#BFDBFE",
        "red" to "#FECACA",
        "lightgray" to "#E4E4E7",
        "darkgray" to "#A1A1AA",
    )

/** Wraps escaped DOCX run HTML with semantic inline tags and allowlisted color/highlight CSS. */
internal fun wrapDocxRunFormatting(
    rPr: Element?,
    inner: String,
): String {
    if (rPr == null) return inner
    val tagged = applyDocxInlineTags(rPr, inner)
    val styles = collectDocxRunStyles(rPr)
    return if (styles.isEmpty()) tagged else "<span style=\"${styles.joinToString(";")}\">$tagged</span>"
}

private fun applyDocxInlineTags(
    rPr: Element,
    inner: String,
): String {
    var wrapped = if (isMonospaceFont(rPr)) "<code>$inner</code>" else inner
    if (hasEnabledToggle(rPr, "b")) wrapped = "<strong>$wrapped</strong>"
    if (hasEnabledToggle(rPr, "i")) wrapped = "<em>$wrapped</em>"
    if (hasEnabledToggle(rPr, "u")) wrapped = "<u>$wrapped</u>"
    if (hasEnabledToggle(rPr, "strike")) wrapped = "<s>$wrapped</s>"
    return when (firstChildElement(rPr, "vertAlign")?.attrValue("val")?.lowercase()) {
        "superscript" -> "<sup>$wrapped</sup>"
        "subscript" -> "<sub>$wrapped</sub>"
        else -> wrapped
    }
}

private fun isMonospaceFont(rPr: Element): Boolean {
    val fonts = firstChildElement(rPr, "rFonts") ?: return false
    val fontName = (fonts.attrValue("ascii") ?: fonts.attrValue("hAnsi"))?.lowercase().orEmpty()
    return fontName.contains("mono") || fontName.contains("courier") || fontName.contains("consolas")
}

private fun hasEnabledToggle(
    rPr: Element,
    localName: String,
): Boolean = firstChildElement(rPr, localName)?.let(::isToggleEnabled) == true

private fun collectDocxRunStyles(rPr: Element): List<String> {
    val styles = mutableListOf<String>()
    firstChildElement(rPr, "color")?.attrValue("val")?.let(::sanitizeHexColor)?.let { styles += "color:$it" }
    firstChildElement(rPr, "highlight")?.attrValue("val")?.lowercase()?.let { HIGHLIGHT_CSS_MAP[it] }?.let {
        styles += "background-color:$it"
    }
    return styles
}

internal fun docxAlignStyleAttr(pPr: Element?): String =
    when (pPr?.let { firstChildElement(it, "jc") }?.attrValue("val")?.lowercase()) {
        "center" -> " style=\"text-align:center\""
        "right" -> " style=\"text-align:right\""
        "both", "justify" -> " style=\"text-align:justify\""
        else -> ""
    }
