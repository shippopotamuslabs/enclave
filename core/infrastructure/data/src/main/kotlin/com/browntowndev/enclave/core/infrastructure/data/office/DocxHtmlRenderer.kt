package com.browntowndev.enclave.core.infrastructure.data.office

import org.w3c.dom.Element

private const val MAX_DOCX_LIST_LEVEL: Int = 8

private data class DocxRenderContext(
    val entries: Map<String, ByteArray>,
    val rels: Map<String, OoxmlRelationship>,
    val styles: DocxStyleMap,
    val numbering: DocxNumberingMap,
    val footnotes: Map<String, String>,
    val imageBudget: ImageBudget,
    val referencedFootnotes: MutableList<String> = mutableListOf(),
)

/** Converts a DOCX OOXML package into a self-contained script-free HTML document. */
internal fun renderDocxToHtml(entries: Map<String, ByteArray>): String? {
    val documentBytes = entries["word/document.xml"] ?: return null
    val doc = parseXmlDocument(documentBytes) ?: return null
    val body = firstChildElement(doc.documentElement, "body") ?: return null
    val context =
        DocxRenderContext(
            entries = entries,
            rels = parseRelationships(entries, "word/_rels/document.xml.rels"),
            styles = parseDocxStyles(entries["word/styles.xml"]),
            numbering = parseDocxNumbering(entries["word/numbering.xml"]),
            footnotes = parseDocxFootnotes(entries["word/footnotes.xml"]),
            imageBudget = ImageBudget(),
        )
    val bodyHtml = renderDocxBody(body, context)
    return wrapOfficeHtmlDocument(title = "Document", extraCss = "", bodyHtml = bodyHtml)
}

private fun renderDocxBody(
    body: Element,
    context: DocxRenderContext,
): String {
    val out = StringBuilder()
    val listStack = mutableListOf<Pair<Int, DocxListKind>>()
    childElements(body).forEach { child ->
        when (child.xmlLocalName()) {
            "p" -> appendDocxParagraphOrListItem(child, context, listStack, out)
            "tbl" -> {
                closeListsToDepth(listStack, 0, out)
                out.append(renderDocxTable(child) { p -> renderDocxParagraphInner(p, context) })
            }
        }
    }
    closeListsToDepth(listStack, 0, out)
    appendFootnotesSection(context, out)
    return if (out.isBlank()) "<p class=\"empty-note\">This document is empty.</p>" else out.toString()
}

private fun appendDocxParagraphOrListItem(
    paragraph: Element,
    context: DocxRenderContext,
    listStack: MutableList<Pair<Int, DocxListKind>>,
    out: StringBuilder,
) {
    val pPr = firstChildElement(paragraph, "pPr")
    val numPr = pPr?.let { firstChildElement(it, "numPr") }
    val numId = numPr?.let { firstChildElement(it, "numId") }?.attrValue("val")
    if (numId != null && numId != "0") {
        val level =
            numPr.let { firstChildElement(it, "ilvl") }?.attrValue("val")?.toIntOrNull()?.coerceIn(0, MAX_DOCX_LIST_LEVEL) ?: 0
        val kind = context.numbering.listKindFor(numId, level)
        syncListStack(listStack, level, kind, out)
        out.append("<li>").append(renderDocxParagraphInner(paragraph, context)).append("</li>")
        return
    }
    closeListsToDepth(listStack, 0, out)
    val styleId = pPr?.let { firstChildElement(it, "pStyle") }?.attrValue("val")
    val heading = context.styles.headingLevelFor(styleId)
    val tag = if (heading != null) "h$heading" else "p"
    val alignCss = docxAlignStyleAttr(pPr)
    val inner = renderDocxParagraphInner(paragraph, context)
    if (inner.isNotEmpty() || heading == null) {
        out.append('<').append(tag).append(alignCss).append('>').append(inner).append("</").append(tag).append('>')
    }
}

private fun renderDocxParagraphInner(
    paragraph: Element,
    context: DocxRenderContext,
): String {
    val out = StringBuilder()
    childElements(paragraph).forEach { child ->
        when (child.xmlLocalName()) {
            "r" -> out.append(renderDocxRun(child, context))
            "hyperlink" -> {
                val inner = childElements(child, "r").joinToString("") { renderDocxRun(it, context) }
                if (inner.isNotEmpty()) out.append("<span class=\"doc-link\">").append(inner).append("</span>")
            }
        }
    }
    return out.toString()
}

private fun renderDocxRun(
    run: Element,
    context: DocxRenderContext,
): String {
    val content = StringBuilder()
    childElements(run).forEach { child -> appendDocxRunChild(child, context, content) }
    if (content.isEmpty()) return ""
    return wrapDocxRunFormatting(firstChildElement(run, "rPr"), content.toString())
}

private fun appendDocxRunChild(
    child: Element,
    context: DocxRenderContext,
    content: StringBuilder,
) {
    when (child.xmlLocalName()) {
        "t" -> content.append(escapeHtml(child.textContent ?: ""))
        "tab" -> content.append("    ")
        "br" -> content.append(if (child.attrValue("type") == "page") "<hr class=\"page-break\">" else "<br>")
        "footnoteReference" -> {
            val id = child.attrValue("id")
            if (id != null && context.footnotes.containsKey(id)) {
                if (id !in context.referencedFootnotes) context.referencedFootnotes += id
                content.append("<sup class=\"footnote-ref\">[").append(escapeHtml(id)).append("]</sup>")
            }
        }
        "drawing", "pict" -> appendDocxImage(child, context, content)
    }
}

private fun appendDocxImage(
    container: Element,
    context: DocxRenderContext,
    out: StringBuilder,
) {
    val blip = findFirstDescendant(container, "blip")
    val relId =
        blip?.relationshipIdAttr("embed")
            ?: findFirstDescendant(container, "imagedata")?.relationshipIdAttr("id")
            ?: return
    val path = resolveInternalRelationshipTarget(context.rels, relId, "word") ?: return
    val dataUri = imageDataUri(context.entries, path, context.imageBudget) ?: return
    out.append("<img src=\"").append(dataUri).append("\" alt=\"Embedded image\">")
}

private fun appendFootnotesSection(
    context: DocxRenderContext,
    out: StringBuilder,
) {
    if (context.referencedFootnotes.isEmpty()) return
    out.append("<section class=\"footnotes\">")
    context.referencedFootnotes.forEach { id ->
        val text = context.footnotes[id] ?: return@forEach
        out.append("<p><strong>[").append(escapeHtml(id)).append("]</strong> ").append(escapeHtml(text)).append("</p>")
    }
    out.append("</section>")
}

private fun syncListStack(
    listStack: MutableList<Pair<Int, DocxListKind>>,
    targetLevel: Int,
    kind: DocxListKind,
    out: StringBuilder,
) {
    closeListsToDepth(listStack, targetLevel + 1, out)
    while (listStack.isNotEmpty() && listStack.last().first == targetLevel && listStack.last().second != kind) {
        val tag = if (listStack.removeAt(listStack.lastIndex).second == DocxListKind.ORDERED) "ol" else "ul"
        out.append("</").append(tag).append('>')
    }
    while (listStack.size <= targetLevel) {
        val nextLevel = listStack.size
        listStack += nextLevel to kind
        val tag = if (kind == DocxListKind.ORDERED) "ol" else "ul"
        out.append('<').append(tag).append('>')
    }
}

private fun closeListsToDepth(
    listStack: MutableList<Pair<Int, DocxListKind>>,
    targetDepth: Int,
    out: StringBuilder,
) {
    while (listStack.size > targetDepth) {
        val tag = if (listStack.removeAt(listStack.lastIndex).second == DocxListKind.ORDERED) "ol" else "ul"
        out.append("</").append(tag).append('>')
    }
}
