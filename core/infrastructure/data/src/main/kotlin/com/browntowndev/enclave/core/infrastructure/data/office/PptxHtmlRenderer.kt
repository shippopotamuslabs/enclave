package com.browntowndev.enclave.core.infrastructure.data.office

import org.w3c.dom.Element

private data class PptxSlideRenderContext(
    val entries: Map<String, ByteArray>,
    val rels: Map<String, OoxmlRelationship>,
    val imageBudget: ImageBudget,
)

/** Converts a PPTX OOXML presentation into stacked slide cards with collapsible speaker notes. */
internal fun renderPptxToHtml(entries: Map<String, ByteArray>): String? {
    val presentationBytes = entries["ppt/presentation.xml"] ?: return null
    val doc = parseXmlDocument(presentationBytes) ?: return null
    val rels = parseRelationships(entries, "ppt/_rels/presentation.xml.rels")
    val slidePaths = resolveOrderedSlidePaths(doc.documentElement, rels)
    if (slidePaths.isEmpty()) {
        return wrapOfficeHtmlDocument(
            title = "Presentation",
            extraCss = PPTX_CSS,
            bodyHtml = "<p class=\"empty-note\">This presentation has no slides.</p>",
        )
    }
    val imageBudget = ImageBudget()
    val bodyHtml =
        buildString {
            slidePaths.forEachIndexed { index, path ->
                append(renderSlideCard(path, index + 1, slidePaths.size, entries, imageBudget))
            }
        }
    return wrapOfficeHtmlDocument(title = "Presentation", extraCss = PPTX_CSS, bodyHtml = bodyHtml)
}

private fun resolveOrderedSlidePaths(
    presentationRoot: Element,
    rels: Map<String, OoxmlRelationship>,
): List<String> {
    val sldIdLst = firstChildElement(presentationRoot, "sldIdLst") ?: return emptyList()
    return childElements(sldIdLst, "sldId").mapNotNull { sldId ->
        val relId = sldId.relationshipIdAttr("id") ?: return@mapNotNull null
        val rel = rels[relId] ?: return@mapNotNull null
        if (rel.isExternal) return@mapNotNull null
        resolveZipTarget("ppt", rel.target)
    }
}

private fun renderSlideCard(
    slidePath: String,
    slideNumber: Int,
    totalSlides: Int,
    entries: Map<String, ByteArray>,
    imageBudget: ImageBudget,
): String {
    val slideBytes = entries[slidePath] ?: return ""
    val slideDoc = parseXmlDocument(slideBytes) ?: return ""
    val relsPath = slidePath.substringBeforeLast('/') + "/_rels/" + slidePath.substringAfterLast('/') + ".rels"
    val context =
        PptxSlideRenderContext(
            entries = entries,
            rels = parseRelationships(entries, relsPath),
            imageBudget = imageBudget,
        )
    val spTree = findFirstDescendant(slideDoc.documentElement, "spTree")
    return buildString {
        append("<article class=\"slide-card\">")
        append("<header class=\"slide-header\">Slide $slideNumber of $totalSlides</header>")
        append("<div class=\"slide-body\">")
        if (spTree != null) {
            renderSlideChildren(spTree, context, this)
        }
        append("</div>")
        renderSpeakerNotes(slidePath, context)?.let { append(it) }
        append("</article>")
    }
}

private fun renderSlideChildren(
    container: Element,
    context: PptxSlideRenderContext,
    out: StringBuilder,
) {
    childElements(container).forEach { child ->
        when (child.xmlLocalName()) {
            "sp" -> appendShapeText(child, out)
            "pic" -> appendSlideImage(child, context, out)
            "graphicFrame" -> findFirstDescendant(child, "tbl")?.let { out.append(renderSlideTable(it, ::renderDrawingParagraphInner)) }
            "grpSp" -> renderSlideChildren(child, context, out)
        }
    }
}

private fun appendShapeText(
    shape: Element,
    out: StringBuilder,
) {
    val txBody = firstChildElement(shape, "txBody") ?: return
    val phType = findFirstDescendant(shape, "ph")?.attrValue("type")?.lowercase()
    val isTitle = phType == "title" || phType == "ctrtitle"
    val isSubtitle = phType == "subtitle"
    childElements(txBody, "p").forEach { paragraph ->
        val inner = renderDrawingParagraphInner(paragraph)
        if (inner.isBlank()) return@forEach
        val pPr = firstChildElement(paragraph, "pPr")
        val hasBullet =
            pPr != null &&
                firstChildElement(pPr, "buNone") == null &&
                (firstChildElement(pPr, "buChar") != null || firstChildElement(pPr, "buAutoNum") != null)
        when {
            isTitle -> out.append("<h2 class=\"slide-title\">").append(inner).append("</h2>")
            isSubtitle -> out.append("<p class=\"slide-subtitle\">").append(inner).append("</p>")
            hasBullet -> {
                val lvl = pPr.attrValue("lvl")?.toIntOrNull()?.coerceIn(0, 5) ?: 0
                out.append("<p class=\"slide-bullet\" style=\"margin-left:${lvl * 16}px\">&bull; ").append(inner).append("</p>")
            }
            else -> out.append("<p>").append(inner).append("</p>")
        }
    }
}

private fun renderDrawingParagraphInner(paragraph: Element): String {
    val out = StringBuilder()
    childElements(paragraph).forEach { child ->
        when (child.xmlLocalName()) {
            "r" -> {
                val text = firstChildElement(child, "t")?.textContent.orEmpty()
                if (text.isNotEmpty()) out.append(formatDrawingRun(firstChildElement(child, "rPr"), escapeHtml(text)))
            }
            "br" -> out.append("<br>")
            "fld" -> firstChildElement(child, "t")?.textContent?.let { out.append(escapeHtml(it)) }
        }
    }
    return out.toString()
}

private fun formatDrawingRun(
    rPr: Element?,
    escapedText: String,
): String {
    if (rPr == null) return escapedText
    var wrapped = escapedText
    val bold = rPr.attrValue("b")
    val italic = rPr.attrValue("i")
    val underline = rPr.attrValue("u")
    val strike = rPr.attrValue("strike")
    if (bold == "1" || bold == "true") wrapped = "<strong>$wrapped</strong>"
    if (italic == "1" || italic == "true") wrapped = "<em>$wrapped</em>"
    if (underline != null && underline != "none") wrapped = "<u>$wrapped</u>"
    if (strike != null && strike != "noStrike") wrapped = "<s>$wrapped</s>"
    val colorHex =
        firstChildElement(rPr, "solidFill")
            ?.let { firstChildElement(it, "srgbClr") }
            ?.attrValue("val")
            ?.let(::sanitizeHexColor)
    return if (colorHex != null) "<span style=\"color:$colorHex\">$wrapped</span>" else wrapped
}

private fun appendSlideImage(
    pic: Element,
    context: PptxSlideRenderContext,
    out: StringBuilder,
) {
    val relId = findFirstDescendant(pic, "blip")?.relationshipIdAttr("embed") ?: return
    val rel = context.rels[relId] ?: return
    if (rel.isExternal) return
    val path = resolveZipTarget("ppt/slides", rel.target) ?: return
    val dataUri = imageDataUri(context.entries, path, context.imageBudget) ?: return
    out.append("<img src=\"").append(dataUri).append("\" alt=\"Slide image\">")
}

private fun renderSpeakerNotes(
    slidePath: String,
    context: PptxSlideRenderContext,
): String? {
    val notesRel = context.rels.values.firstOrNull { it.type.endsWith("/notesSlide") && !it.isExternal }
    val notesPath = notesRel?.let { resolveZipTarget(slidePath.substringBeforeLast('/'), it.target) }
    val notesDoc = notesPath?.let { context.entries[it] }?.let(::parseXmlDocument) ?: return null
    val paragraphs = collectSpeakerNoteParagraphs(notesDoc.documentElement)
    if (paragraphs.isEmpty()) return null
    val notesHtml = paragraphs.joinToString("") { "<p>$it</p>" }
    return "<details class=\"slide-notes\"><summary>Speaker notes</summary>$notesHtml</details>"
}

private fun collectSpeakerNoteParagraphs(notesRoot: Element): List<String> {
    val container = findFirstDescendant(notesRoot, "spTree") ?: notesRoot
    val paragraphs = mutableListOf<String>()
    childElements(container, "sp").forEach { sp ->
        val phType = findFirstDescendant(sp, "ph")?.attrValue("type")?.lowercase()
        if (phType == "sldnum" || phType == "sldimg") return@forEach
        val tx = firstChildElement(sp, "txBody") ?: return@forEach
        childElements(tx, "p").map(::renderDrawingParagraphInner).filterTo(paragraphs) { it.isNotBlank() }
    }
    return paragraphs
}

private const val PPTX_CSS: String =
    ".slide-card{background:var(--enclave-surface);border:1px solid var(--enclave-border);" +
        "border-radius:12px;margin-bottom:16px;overflow:hidden;}" +
        ".slide-header{padding:8px 14px;background:var(--enclave-surface-sunken);" +
        "color:var(--enclave-text-muted);font-size:0.8em;font-weight:600;border-bottom:1px solid var(--enclave-border);}" +
        ".slide-body{padding:16px;}" +
        ".slide-title{margin-top:0;font-size:1.3em;}" +
        ".slide-subtitle{color:var(--enclave-text-muted);font-size:1.05em;}" +
        ".slide-bullet{margin-bottom:0.4em;}" +
        ".slide-notes{border-top:1px solid var(--enclave-border);padding:10px 14px;font-size:0.88em;" +
        "color:var(--enclave-text-muted);background:var(--enclave-surface-sunken);}" +
        ".slide-notes summary{cursor:pointer;font-weight:600;color:var(--enclave-text);}"
