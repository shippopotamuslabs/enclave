package com.browntowndev.enclave.core.infrastructure.data.office

import org.w3c.dom.Element

/** Renders a PPTX DrawingML `a:tbl` element with `gridSpan`, `rowSpan`, `hMerge`, and `vMerge`. */
internal fun renderSlideTable(
    table: Element,
    renderParagraph: (Element) -> String,
): String =
    buildString {
        append("<div class=\"table-wrap\"><table>")
        childElements(table, "tr").forEachIndexed { rowIndex, row ->
            val tag = if (rowIndex == 0) "th" else "td"
            append("<tr>")
            childElements(row, "tc").forEach { cell -> appendSlideTableCell(cell, tag, renderParagraph, this) }
            append("</tr>")
        }
        append("</table></div>")
    }

private fun appendSlideTableCell(
    cell: Element,
    tag: String,
    renderParagraph: (Element) -> String,
    out: StringBuilder,
) {
    if (cell.attrValue("hMerge") == "1" || cell.attrValue("vMerge") == "1") return
    val colSpan = cell.attrValue("gridSpan")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
    val rowSpan = cell.attrValue("rowSpan")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
    out.append('<').append(tag)
    if (colSpan > 1) out.append(" colspan=\"").append(colSpan).append('"')
    if (rowSpan > 1) out.append(" rowspan=\"").append(rowSpan).append('"')
    out.append('>')
    val text =
        firstChildElement(cell, "txBody")
            ?.let { tx -> childElements(tx, "p").joinToString("<br>") { renderParagraph(it) } }
            .orEmpty()
    out.append(text).append("</").append(tag).append('>')
}
