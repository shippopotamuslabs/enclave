package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing


/**
 * Splits stored preview lines into a heading plus body lines (ENC-1281).
 * Markdown headings keep their `#` marker from extraction and always count
 * when a body follows. Plain text promotes a short first line only when a
 * blank line or a longer body line follows it. A lone line stays body.
 */
internal fun parseMiniPage(
    text: String,
    markdown: Boolean,
): MiniPage {
    val lines = text.lines().dropWhile { it.isBlank() }
    if (lines.isEmpty()) return MiniPage(heading = null, bodyLines = emptyList())
    val first = lines.first().trim()
    val rest = collapseBlanks(lines.drop(1))
    val markdownHeading =
        if (markdown && first.startsWith("#") && rest.isNotEmpty()) first.trimStart('#').trim() else null
    val shortFirst = first.length <= MAX_HEADING_CHARS
    val secondLine = lines.getOrNull(1)
    val standsAlone = secondLine == null || secondLine.isBlank() || secondLine.trim().length > MAX_HEADING_CHARS
    val wantsPlainHeading = !markdown && shortFirst && rest.isNotEmpty() && standsAlone
    val plainHeading = if (wantsPlainHeading) first else null
    val heading = markdownHeading ?: plainHeading
    return if (heading != null) {
        MiniPage(heading = heading, bodyLines = rest.take(MAX_BODY_LINES))
    } else {
        MiniPage(heading = null, bodyLines = collapseBlanks(lines).take(MAX_BODY_LINES))
    }
}

private fun collapseBlanks(lines: List<String>): List<String> {
    val out = mutableListOf<String>()
    var previousBlank = true
    lines.forEach { line ->
        val blank = line.isBlank()
        if (blank && previousBlank) return@forEach
        out += if (blank) "" else line.trimEnd()
        previousBlank = blank
    }
    while (out.lastOrNull() == "") out.removeAt(out.lastIndex)
    return out
}

/**
 * First CSV rows for the table preview (ENC-1281): at most 5 rows and 4
 * columns; a row with more columns marks its last shown cell with an
 * ellipsis. Naive comma split — quoted commas are rare in preview rows.
 */
internal fun parseCsvRows(text: String): List<List<String>> {
    val allLines = text.lineSequence().filter { it.isNotBlank() }.toList()
    val truncated = allLines.size > MAX_CSV_ROWS
    val parsed =
        allLines.take(MAX_CSV_ROWS).map { line ->
            val cells = line.split(',').map { it.trim() }
            if (cells.size > MAX_CSV_COLUMNS) {
                cells.take(MAX_CSV_COLUMNS).mapIndexed { index, cell ->
                    if (index == MAX_CSV_COLUMNS - 1) "$cell…" else cell
                }
            } else {
                cells
            }
        }
    val columns = parsed.maxOfOrNull { it.size } ?: 0
    val padded = parsed.map { row -> row + List(columns - row.size) { "" } }
    if (!truncated || padded.isEmpty()) return padded
    val last = padded.last()
    return padded.dropLast(1) + listOf(listOf(last.firstOrNull().orEmpty() + "…") + last.drop(1))
}

/** First code lines with indentation preserved (ENC-1281). */
internal fun codeLines(text: String): List<String> =
    text
        .lineSequence()
        .map { it.trimEnd() }
        .dropWhile { it.isBlank() }
        .take(MAX_CODE_LINES)
        .toList()

internal const val MAX_HEADING_CHARS: Int = 64
internal const val MAX_BODY_LINES: Int = 6
internal const val MAX_CSV_ROWS: Int = 5
internal const val MAX_CSV_COLUMNS: Int = 4
internal const val MAX_CODE_LINES: Int = 8

/** Plain excerpt block for compact thumbs and untyped text (ENC-1281). */
@Composable
internal fun TextFamilyPreview(
    textFamily: com.browntowndev.enclave.domain.model.library.LibraryTextFamily,
    excerpt: String,
) {
    val remembered = androidx.compose.runtime.remember(excerpt, textFamily) { excerpt }
    when (textFamily) {
        com.browntowndev.enclave.domain.model.library.LibraryTextFamily.CSV ->
            CsvTablePreview(rows = parseCsvRows(remembered))
        com.browntowndev.enclave.domain.model.library.LibraryTextFamily.JSON ->
            CodePreview(lines = codeLines(remembered))
        com.browntowndev.enclave.domain.model.library.LibraryTextFamily.MARKDOWN ->
            MiniPagePreview(page = parseMiniPage(remembered, markdown = true))
        com.browntowndev.enclave.domain.model.library.LibraryTextFamily.PLAIN ->
            MiniPagePreview(page = parseMiniPage(remembered, markdown = false))
        com.browntowndev.enclave.domain.model.library.LibraryTextFamily.OTHER -> PlainExcerptText(text = remembered)
    }
}


/** Page surface inset inside the square: surfaceBase sheet, 1dp subtle border. */
@Composable
private fun MiniPageSurface(content: @Composable () -> Unit) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(ShippopotamusSpacing.s12),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(EnclaveThemeAccessor.colors.surfaceBase, EnclaveThemeAccessor.shapes.panel)
                    .border(1.dp, EnclaveThemeAccessor.colors.borderSubtle, EnclaveThemeAccessor.shapes.panel)
                    .padding(ShippopotamusSpacing.s12),
        ) {
            content()
        }
    }
}

@Composable
private fun MiniPagePreview(page: MiniPage) {
    MiniPageSurface {
        Column(modifier = Modifier.fillMaxSize()) {
            page.heading?.let { heading ->
                Text(
                    text = heading,
                    style = EnclaveThemeAccessor.spec.typography.titleMedium,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(modifier = Modifier.size(ShippopotamusSpacing.s8))
            }
            Text(
                text = page.bodyLines.joinToString(separator = "\n"),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
                maxLines = 7,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CsvTablePreview(rows: List<List<String>>) {
    val columnWeights =
        (0 until MAX_CSV_COLUMNS).map { col ->
            rows.maxOfOrNull { row -> row.getOrNull(col)?.length ?: 0 }?.coerceIn(1, 12) ?: 1
        }
    MiniPageSurface {
        Column(modifier = Modifier.fillMaxSize()) {
            rows.forEachIndexed { rowIndex, row ->
                CsvTableRow(row = row, isHeader = rowIndex == 0, columnWeights = columnWeights, showDivider = rowIndex > 0)
            }
        }
    }
}

@Composable
private fun CsvTableRow(
    row: List<String>,
    isHeader: Boolean,
    columnWeights: List<Int>,
    showDivider: Boolean,
) {
    if (showDivider) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(EnclaveThemeAccessor.colors.borderSubtle),
        )
    }
    Row(modifier = Modifier.fillMaxWidth()) {
        row.forEachIndexed { colIndex, cell ->
            if (colIndex > 0) {
                Box(modifier = Modifier.size(ShippopotamusSpacing.s4))
            }
            Text(
                text = cell,
                style =
                    EnclaveThemeAccessor.spec.typography.labelSmall.copy(
                        fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                color = EnclaveThemeAccessor.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier.weight(columnWeights.getOrElse(colIndex) { 1 }.toFloat())
                        .padding(vertical = ShippopotamusSpacing.s4),
            )
        }
    }
}

@Composable
private fun CodePreview(lines: List<String>) {
    MiniPageSurface {
        Column(modifier = Modifier.fillMaxSize()) {
            lines.forEach { line ->
                Text(
                    text = line,
                    style =
                        EnclaveThemeAccessor.spec.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                    color = EnclaveThemeAccessor.colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Parsed mini document page for text-family previews (ENC-1281). */
internal data class MiniPage(
    val heading: String?,
    val bodyLines: List<String>,
)
