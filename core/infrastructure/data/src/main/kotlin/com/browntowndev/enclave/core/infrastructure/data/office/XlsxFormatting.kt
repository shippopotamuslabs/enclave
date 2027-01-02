package com.browntowndev.enclave.core.infrastructure.data.office

import org.w3c.dom.Element
import java.time.DateTimeException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val MAX_SHEET_ROWS: Int = 2_000
internal const val MAX_SHEET_COLS: Int = 100
private const val MAX_COL_LETTERS: Int = 3
private val CELL_REF_PATTERN: Regex = Regex("^([A-Za-z]+)(\\d+)$")
private val BUILT_IN_DATE_FORMAT_IDS: Set<Int> = (14..22).toSet() + setOf(45, 46, 47)
private val EXCEL_1900_EPOCH: LocalDate = LocalDate.of(1899, 12, 30)
private val EXCEL_1904_EPOCH: LocalDate = LocalDate.of(1904, 1, 1)
private val QUOTED_LITERAL_PATTERN: Regex = Regex("\"[^\"]*\"")
private val DATE_TOKEN_PATTERN: Regex = Regex("[ymdhMs]")
private const val ALPHABET_SIZE: Int = 26
private const val LOTUS_LEAP_BUG_LAST_DAY: Long = 59L

internal data class XlsxCellPosition(
    val row: Int,
    val col: Int,
)

internal data class XlsxMergeSpan(
    val rowSpan: Int,
    val colSpan: Int,
)

internal data class XlsxMergeInfo(
    val spans: Map<XlsxCellPosition, XlsxMergeSpan>,
    val covered: Set<XlsxCellPosition>,
)

/** Parses `xl/sharedStrings.xml` including both plain `<si><t>` and rich `<si><r><t>` items. */
internal fun parseXlsxSharedStrings(bytes: ByteArray?): List<String> {
    if (bytes == null) return emptyList()
    val doc = parseXmlDocument(bytes) ?: return emptyList()
    return childElements(doc.documentElement, "si").map { si ->
        val plain = collectText(si, "t")
        if (plain.isNotEmpty()) {
            plain
        } else {
            childElements(si, "r").joinToString("") { run -> collectText(run, "t") }
        }
    }
}

/** Parses `xl/styles.xml` and returns the set of `cellXfs` style indices representing dates. */
internal fun parseXlsxDateStyleIndices(bytes: ByteArray?): Set<Int> {
    if (bytes == null) return emptySet()
    val doc = parseXmlDocument(bytes) ?: return emptySet()
    val customDateIds = mutableSetOf<Int>()
    firstChildElement(doc.documentElement, "numFmts")?.let { numFmts ->
        childElements(numFmts, "numFmt").forEach { fmt ->
            val id = fmt.attrValue("numFmtId")?.toIntOrNull() ?: return@forEach
            val code = fmt.attrValue("formatCode").orEmpty()
            if (isDateFormatCode(code)) customDateIds += id
        }
    }
    val result = mutableSetOf<Int>()
    firstChildElement(doc.documentElement, "cellXfs")?.let { cellXfs ->
        childElements(cellXfs, "xf").forEachIndexed { index, xf ->
            val numFmtId = xf.attrValue("numFmtId")?.toIntOrNull() ?: return@forEachIndexed
            if (numFmtId in BUILT_IN_DATE_FORMAT_IDS || numFmtId in customDateIds) {
                result += index
            }
        }
    }
    return result
}

private fun isDateFormatCode(rawCode: String): Boolean {
    val stripped = QUOTED_LITERAL_PATTERN.replace(rawCode, "").replace(Regex("\\\\."), "")
    val withoutColor = stripped.replace(Regex("\\[[^]]*]"), "")
    return DATE_TOKEN_PATTERN.containsMatchIn(withoutColor)
}

/** Formats an Excel numeric serial date into ISO `YYYY-MM-DD` (handling 1900 Lotus offset and 1904 mode). */
internal fun formatExcelSerialDate(
    serialText: String,
    use1904: Boolean,
): String {
    val serial = serialText.toDoubleOrNull()?.toLong() ?: return serialText
    return try {
        val date =
            if (use1904) {
                EXCEL_1904_EPOCH.plusDays(serial)
            } else {
                val adjusted = if (serial in 1..LOTUS_LEAP_BUG_LAST_DAY) serial + 1 else serial
                EXCEL_1900_EPOCH.plusDays(adjusted)
            }
        date.format(DateTimeFormatter.ISO_LOCAL_DATE)
    } catch (_: DateTimeException) {
        serialText
    } catch (_: ArithmeticException) {
        serialText
    }
}

/** Converts an Excel A1 reference (e.g. `"AB12"`) into zero-based row/column coordinates. */
internal fun parseCellRef(ref: String?): XlsxCellPosition? {
    val match = ref?.let { CELL_REF_PATTERN.matchEntire(it.trim()) } ?: return null
    val letters = match.groupValues[1].uppercase(Locale.ROOT)
    if (letters.length > MAX_COL_LETTERS) return null
    val row = match.groupValues[2].toIntOrNull()?.minus(1) ?: return null
    if (row < 0) return null
    var col = 0
    letters.forEach { ch -> col = col * ALPHABET_SIZE + (ch - 'A' + 1) }
    return XlsxCellPosition(row = row, col = col - 1)
}

/** Converts a zero-based column index into Excel column letters (`0 -> "A"`, `26 -> "AA"`). */
internal fun columnIndexToLetters(index: Int): String {
    var current = index
    val out = StringBuilder()
    while (current >= 0) {
        out.append(('A' + (current % ALPHABET_SIZE)))
        current = current / ALPHABET_SIZE - 1
    }
    return out.reverse().toString()
}

/** Parses `<mergeCells>` definitions into span and covered-cell maps. */
internal fun parseXlsxMerges(worksheetEl: Element): XlsxMergeInfo {
    val container = firstChildElement(worksheetEl, "mergeCells") ?: return XlsxMergeInfo(emptyMap(), emptySet())
    val spans = mutableMapOf<XlsxCellPosition, XlsxMergeSpan>()
    val covered = mutableSetOf<XlsxCellPosition>()
    childElements(container, "mergeCell").forEach { el ->
        val parts = el.attrValue("ref")?.split(':') ?: return@forEach
        if (parts.size != 2) return@forEach
        val start = parseCellRef(parts[0]) ?: return@forEach
        val end = parseCellRef(parts[1]) ?: return@forEach
        if (end.row < start.row || end.col < start.col) return@forEach
        if (start.row >= MAX_SHEET_ROWS || start.col >= MAX_SHEET_COLS) return@forEach
        val clampedEnd =
            XlsxCellPosition(
                row = minOf(end.row, MAX_SHEET_ROWS - 1),
                col = minOf(end.col, MAX_SHEET_COLS - 1),
            )
        spans[start] = XlsxMergeSpan(rowSpan = clampedEnd.row - start.row + 1, colSpan = clampedEnd.col - start.col + 1)
        markCoveredCells(start, clampedEnd, covered)
    }
    return XlsxMergeInfo(spans, covered)
}

private fun markCoveredCells(
    start: XlsxCellPosition,
    end: XlsxCellPosition,
    covered: MutableSet<XlsxCellPosition>,
) {
    for (r in start.row..end.row) {
        for (c in start.col..end.col) {
            if (r != start.row || c != start.col) covered += XlsxCellPosition(r, c)
        }
    }
}
