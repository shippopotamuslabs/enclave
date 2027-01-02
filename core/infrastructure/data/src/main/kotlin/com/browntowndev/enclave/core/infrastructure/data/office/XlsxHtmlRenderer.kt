package com.browntowndev.enclave.core.infrastructure.data.office

import org.w3c.dom.Element

private data class XlsxSheetInfo(
    val name: String,
    val path: String,
)

private data class XlsxRenderContext(
    val entries: Map<String, ByteArray>,
    val sharedStrings: List<String>,
    val dateStyleIndices: Set<Int>,
    val use1904: Boolean,
)

private data class XlsxSheetGrid(
    val cells: Map<XlsxCellPosition, String>,
    val merges: XlsxMergeInfo,
    val maxRow: Int,
    val maxCol: Int,
    val rowsTruncated: Boolean,
    val colsTruncated: Boolean,
)

/** Converts an XLSX OOXML workbook into a pure-CSS tabbed HTML document (zero JavaScript). */
internal fun renderXlsxToHtml(entries: Map<String, ByteArray>): String? {
    val workbookBytes = entries["xl/workbook.xml"] ?: return null
    val workbookDoc = parseXmlDocument(workbookBytes) ?: return null
    val workbookPr = firstChildElement(workbookDoc.documentElement, "workbookPr")
    val use1904 = workbookPr?.attrValue("date1904")?.let { it == "1" || it.equals("true", ignoreCase = true) } == true
    val rels = parseRelationships(entries, "xl/_rels/workbook.xml.rels")
    val sheets = parseWorkbookSheets(workbookDoc.documentElement, rels)
    if (sheets.isEmpty()) {
        return wrapOfficeHtmlDocument(
            title = "Workbook",
            extraCss = XLSX_CSS,
            bodyHtml = "<p class=\"empty-note\">This workbook has no visible sheets.</p>",
        )
    }
    val context =
        XlsxRenderContext(
            entries = entries,
            sharedStrings = parseXlsxSharedStrings(entries["xl/sharedStrings.xml"]),
            dateStyleIndices = parseXlsxDateStyleIndices(entries["xl/styles.xml"]),
            use1904 = use1904,
        )
    val tabCss =
        buildString {
            for (index in sheets.indices) {
                append("#xlsx-tab-$index:checked~.xlsx-tabs label[for=\"xlsx-tab-$index\"]{")
                append("background:var(--enclave-accent);color:#FFFFFF;border-color:var(--enclave-accent);}")
                append("#xlsx-tab-$index:checked~.xlsx-panels .xlsx-panel-$index{display:block;}")
            }
        }
    val bodyHtml = buildSheetTabsHtml(sheets, context)
    return wrapOfficeHtmlDocument(title = "Workbook", extraCss = XLSX_CSS + tabCss, bodyHtml = bodyHtml)
}

private fun parseWorkbookSheets(
    workbookRoot: Element,
    rels: Map<String, OoxmlRelationship>,
): List<XlsxSheetInfo> {
    val sheetsEl = firstChildElement(workbookRoot, "sheets") ?: return emptyList()
    return childElements(sheetsEl, "sheet").mapNotNull { sheetEl ->
        val state = sheetEl.attrValue("state")?.lowercase()
        if (state == "hidden" || state == "veryhidden") return@mapNotNull null
        val relId = sheetEl.relationshipIdAttr("id") ?: return@mapNotNull null
        val path = resolveInternalRelationshipTarget(rels, relId, "xl") ?: return@mapNotNull null
        val name = sheetEl.attrValue("name").orEmpty().ifBlank { "Sheet" }
        XlsxSheetInfo(name = name, path = path)
    }
}

private fun buildSheetTabsHtml(
    sheets: List<XlsxSheetInfo>,
    context: XlsxRenderContext,
): String =
    buildString {
        append("<div class=\"xlsx-workbook\">")
        sheets.indices.forEach { index ->
            val checked = if (index == 0) " checked" else ""
            append("<input class=\"xlsx-radio\" type=\"radio\" name=\"xlsx-sheet\" id=\"xlsx-tab-$index\"$checked>")
        }
        if (sheets.size > 1) {
            append("<div class=\"xlsx-tabs\">")
            sheets.forEachIndexed { index, sheet ->
                append("<label for=\"xlsx-tab-$index\">").append(escapeHtml(sheet.name)).append("</label>")
            }
            append("</div>")
        }
        append("<div class=\"xlsx-panels\">")
        sheets.forEachIndexed { index, sheet ->
            append("<section class=\"xlsx-panel xlsx-panel-$index\">")
            append(renderWorksheet(sheet, context))
            append("</section>")
        }
        append("</div></div>")
    }

private fun renderWorksheet(
    sheet: XlsxSheetInfo,
    context: XlsxRenderContext,
): String {
    val bytes = context.entries[sheet.path] ?: return "<p class=\"empty-note\">Sheet data is missing.</p>"
    val doc = parseXmlDocument(bytes) ?: return "<p class=\"empty-note\">Sheet could not be parsed.</p>"
    val grid = extractSheetGrid(doc.documentElement, context)
    if (grid.cells.isEmpty()) return "<p class=\"empty-note\">This sheet is empty.</p>"
    return buildWorksheetTableHtml(grid)
}

private fun extractSheetGrid(
    worksheetRoot: Element,
    context: XlsxRenderContext,
): XlsxSheetGrid {
    val merges = parseXlsxMerges(worksheetRoot)
    val sheetData = firstChildElement(worksheetRoot, "sheetData")
    val acc = SheetGridAccumulator()
    if (sheetData != null) {
        childElements(sheetData, "row").forEachIndexed { rowIdx, rowEl ->
            readWorksheetRow(rowEl, rowIdx, context, acc)
        }
    }
    return XlsxSheetGrid(acc.cells, merges, acc.maxRow, acc.maxCol, acc.rowsTruncated, acc.colsTruncated)
}

private class SheetGridAccumulator(
    val cells: MutableMap<XlsxCellPosition, String> = mutableMapOf(),
    var maxRow: Int = -1,
    var maxCol: Int = -1,
    var rowsTruncated: Boolean = false,
    var colsTruncated: Boolean = false,
)

private fun readWorksheetRow(
    rowEl: Element,
    fallbackRowIdx: Int,
    context: XlsxRenderContext,
    acc: SheetGridAccumulator,
) {
    val rowNumber = rowEl.attrValue("r")?.toIntOrNull()?.minus(1) ?: fallbackRowIdx
    if (rowNumber !in 0 until MAX_SHEET_ROWS) {
        if (rowNumber >= MAX_SHEET_ROWS) acc.rowsTruncated = true
        return
    }
    childElements(rowEl, "c").forEachIndexed { colIdx, cellEl ->
        recordWorksheetCell(cellEl, rowNumber, colIdx, context, acc)
    }
}

private fun recordWorksheetCell(
    cellEl: Element,
    rowNumber: Int,
    colIdx: Int,
    context: XlsxRenderContext,
    acc: SheetGridAccumulator,
) {
    val pos = parseCellRef(cellEl.attrValue("r")) ?: XlsxCellPosition(rowNumber, colIdx)
    if (pos.row !in 0 until MAX_SHEET_ROWS) {
        if (pos.row >= MAX_SHEET_ROWS) acc.rowsTruncated = true
        return
    }
    if (pos.col !in 0 until MAX_SHEET_COLS) {
        if (pos.col >= MAX_SHEET_COLS) acc.colsTruncated = true
        return
    }
    val text = readCellValue(cellEl, context)
    if (text.isNotEmpty()) {
        acc.cells[pos] = text
        acc.maxRow = maxOf(acc.maxRow, pos.row)
        acc.maxCol = maxOf(acc.maxCol, pos.col)
    }
}

private fun readCellValue(
    cellEl: Element,
    context: XlsxRenderContext,
): String {
    val type = cellEl.attrValue("t")
    val valueText = firstChildElement(cellEl, "v")?.textContent
    return when (type) {
        "s" -> valueText?.toIntOrNull()?.let { context.sharedStrings.getOrNull(it) }.orEmpty()
        "inlineStr" -> firstChildElement(cellEl, "is")?.let { collectText(it, "t") }.orEmpty()
        "b" -> if (valueText == "1") "TRUE" else "FALSE"
        "str", "e" -> valueText.orEmpty()
        else -> {
            val raw = valueText ?: firstChildElement(cellEl, "f")?.textContent?.let { "=$it" }.orEmpty()
            val styleIdx = cellEl.attrValue("s")?.toIntOrNull()
            if (styleIdx != null && styleIdx in context.dateStyleIndices) {
                formatExcelSerialDate(raw, context.use1904)
            } else {
                raw
            }
        }
    }
}

private fun buildWorksheetTableHtml(grid: XlsxSheetGrid): String =
    buildString {
        append("<div class=\"table-wrap\"><table class=\"xlsx-table\"><thead><tr><th class=\"row-num\"></th>")
        for (c in 0..grid.maxCol) append("<th>").append(columnIndexToLetters(c)).append("</th>")
        append("</tr></thead><tbody>")
        for (r in 0..grid.maxRow) appendWorksheetRowHtml(r, grid, this)
        append("</tbody></table></div>")
        if (grid.rowsTruncated || grid.colsTruncated) {
            append("<p class=\"truncation-note\">Enclave shows the first $MAX_SHEET_ROWS rows and $MAX_SHEET_COLS columns.</p>")
        }
    }

private fun appendWorksheetRowHtml(
    rowIndex: Int,
    grid: XlsxSheetGrid,
    out: StringBuilder,
) {
    out.append("<tr><th class=\"row-num\">").append(rowIndex + 1).append("</th>")
    for (c in 0..grid.maxCol) {
        val pos = XlsxCellPosition(rowIndex, c)
        if (pos in grid.merges.covered) continue
        val span = grid.merges.spans[pos]
        out.append("<td")
        if (span != null && span.colSpan > 1) out.append(" colspan=\"").append(span.colSpan).append('"')
        if (span != null && span.rowSpan > 1) out.append(" rowspan=\"").append(span.rowSpan).append('"')
        out.append('>').append(escapeHtml(grid.cells[pos].orEmpty())).append("</td>")
    }
    out.append("</tr>")
}

private const val XLSX_CSS: String =
    ".xlsx-radio{display:none;}" +
        ".xlsx-tabs{display:flex;flex-wrap:wrap;gap:6px;margin-bottom:12px;}" +
        ".xlsx-tabs label{padding:6px 12px;border-radius:16px;border:1px solid var(--enclave-border);" +
        "background:var(--enclave-surface);color:var(--enclave-text);font-size:0.85em;cursor:pointer;}" +
        ".xlsx-panel{display:none;}" +
        ".xlsx-table{width:auto;min-width:100%;font-size:0.88em;}" +
        ".xlsx-table thead th{position:sticky;top:0;text-align:center;}" +
        ".xlsx-table .row-num{background:var(--enclave-surface-sunken);color:var(--enclave-text-muted);" +
        "text-align:right;font-weight:500;width:36px;}" +
        ".xlsx-table td{white-space:pre-wrap;min-width:64px;}"
