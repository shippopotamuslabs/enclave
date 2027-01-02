package com.browntowndev.enclave.core.infrastructure.data.office

import org.w3c.dom.Element

private data class DocxCellMeta(
    val element: Element,
    val isHeader: Boolean,
    val colSpan: Int,
    val rowSpan: Int,
    val isMergedContinuation: Boolean,
    val shadingHex: String?,
)

/** Renders a DOCX `w:tbl` element with `w:tblHeader`, `w:gridSpan`, `w:vMerge`, and cell shading. */
internal fun renderDocxTable(
    tableElement: Element,
    renderParagraph: (Element) -> String,
): String {
    val rows = childElements(tableElement, "tr")
    if (rows.isEmpty()) return ""
    val grid = buildCellGrid(rows)
    applyVerticalMerges(grid)
    val out = StringBuilder("<div class=\"table-wrap\"><table>")
    grid.forEach { rowCells ->
        out.append("<tr>")
        rowCells.forEach { cell ->
            if (!cell.isMergedContinuation) {
                appendDocxTableCell(out, cell, renderParagraph)
            }
        }
        out.append("</tr>")
    }
    out.append("</table></div>")
    return out.toString()
}

private fun buildCellGrid(rows: List<Element>): List<MutableList<DocxCellMeta>> =
    rows.map { row ->
        val isHeader = firstChildElement(row, "trPr")?.let { firstChildElement(it, "tblHeader") } != null
        childElements(row, "tc").mapTo(mutableListOf()) { cell ->
            val tcPr = firstChildElement(cell, "tcPr")
            val colSpan =
                tcPr?.let { firstChildElement(it, "gridSpan") }?.attrValue("val")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val vMergeEl = tcPr?.let { firstChildElement(it, "vMerge") }
            val vMergeVal = vMergeEl?.attrValue("val")?.lowercase()
            val isContinuation = vMergeEl != null && vMergeVal != "restart"
            val shadingHex = tcPr?.let { firstChildElement(it, "shd") }?.attrValue("fill")?.let(::sanitizeHexColor)
            DocxCellMeta(
                element = cell,
                isHeader = isHeader,
                colSpan = colSpan,
                rowSpan = 1,
                isMergedContinuation = isContinuation,
                shadingHex = shadingHex,
            )
        }
    }

private fun applyVerticalMerges(grid: List<MutableList<DocxCellMeta>>) {
    val activeOrigin = mutableMapOf<Int, Pair<Int, Int>>()
    grid.forEachIndexed { rowIndex, row ->
        var colCursor = 0
        row.forEachIndexed { cellIndex, cell ->
            if (cell.isMergedContinuation) {
                val origin = activeOrigin[colCursor]
                if (origin != null) {
                    val prev = grid[origin.first][origin.second]
                    grid[origin.first][origin.second] = prev.copy(rowSpan = prev.rowSpan + 1)
                }
            } else {
                activeOrigin[colCursor] = rowIndex to cellIndex
            }
            colCursor += cell.colSpan
        }
    }
}

private fun appendDocxTableCell(
    out: StringBuilder,
    cell: DocxCellMeta,
    renderParagraph: (Element) -> String,
) {
    val tag = if (cell.isHeader) "th" else "td"
    out.append('<').append(tag)
    if (cell.colSpan > 1) out.append(" colspan=\"").append(cell.colSpan).append('"')
    if (cell.rowSpan > 1) out.append(" rowspan=\"").append(cell.rowSpan).append('"')
    if (cell.shadingHex != null) out.append(" style=\"background-color:").append(cell.shadingHex).append('"')
    out.append('>')
    out.append(childElements(cell.element, "p").joinToString("<br>") { renderParagraph(it) })
    out.append("</").append(tag).append('>')
}
