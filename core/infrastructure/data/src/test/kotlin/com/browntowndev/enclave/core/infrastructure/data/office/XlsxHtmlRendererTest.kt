package com.browntowndev.enclave.core.infrastructure.data.office

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class XlsxHtmlRendererTest {
    @Test
    fun `renders multi-sheet pure-css tabs with shared strings, dates, formulas, and merges`() {
        val entries =
            textEntries(
                "xl/workbook.xml" to
                    """
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                              xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <workbookPr date1904="0"/>
                      <sheets>
                        <sheet name="Summary" sheetId="1" r:id="rId1"/>
                        <sheet name="Data &lt;Raw&gt;" sheetId="2" r:id="rId2"/>
                      </sheets>
                    </workbook>
                    """.trimIndent(),
                "xl/_rels/workbook.xml.rels" to
                    """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Type="worksheet" Target="worksheets/sheet1.xml"/>
                      <Relationship Id="rId2" Type="worksheet" Target="worksheets/sheet2.xml"/>
                    </Relationships>
                    """.trimIndent(),
                "xl/sharedStrings.xml" to
                    """
                    <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <si><t>Quarter</t></si>
                      <si><r><t>Rich </t></r><r><t>Text</t></r></si>
                    </sst>
                    """.trimIndent(),
                "xl/styles.xml" to
                    """
                    <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <cellXfs>
                        <xf numFmtId="0"/>
                        <xf numFmtId="14"/>
                      </cellXfs>
                    </styleSheet>
                    """.trimIndent(),
                "xl/worksheets/sheet1.xml" to
                    """
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData>
                        <row r="1">
                          <c r="A1" t="s"><v>0</v></c>
                          <c r="B1" t="s"><v>1</v></c>
                          <c r="C1" t="inlineStr"><is><t>&lt;b&gt;Hi&lt;/b&gt;</t></is></c>
                        </row>
                        <row r="2">
                          <c r="A2" s="1"><v>45658</v></c>
                          <c r="B2" t="b"><v>1</v></c>
                          <c r="C2"><f>SUM(A1:A2)</f></c>
                        </row>
                      </sheetData>
                      <mergeCells><mergeCell ref="A1:B1"/></mergeCells>
                    </worksheet>
                    """.trimIndent(),
                "xl/worksheets/sheet2.xml" to
                    """
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData><row r="1"><c r="A1" t="e"><v>#DIV/0!</v></c></row></sheetData>
                    </worksheet>
                    """.trimIndent(),
            )

        val html = requireNotNull(renderXlsxToHtml(entries))
        assertTrue(html.contains("type=\"radio\" name=\"xlsx-sheet\""))
        assertTrue(html.contains("Data &lt;Raw&gt;"))
        assertTrue(html.contains("<td colspan=\"2\">Quarter</td>"))
        assertTrue(html.contains("2025-01-01"))
        assertTrue(html.contains("TRUE"))
        assertTrue(html.contains("=SUM(A1:A2)"))
        assertTrue(html.contains("&lt;b&gt;Hi&lt;/b&gt;"))
        assertTrue(html.contains("#DIV/0!"))
        assertFalse(html.contains("<script"))
    }

    @Test
    fun `converts column indices and 1904 dates accurately`() {
        assertEquals("A", columnIndexToLetters(0))
        assertEquals("Z", columnIndexToLetters(25))
        assertEquals("AA", columnIndexToLetters(26))
        assertEquals("AB", columnIndexToLetters(27))
        assertEquals(XlsxCellPosition(row = 11, col = 27), parseCellRef("AB12"))
        assertEquals("1904-01-01", formatExcelSerialDate("0", use1904 = true))
        assertEquals("1900-01-01", formatExcelSerialDate("1", use1904 = false))
        assertEquals("1e15", formatExcelSerialDate("1e15", use1904 = false))
        assertEquals(null, parseCellRef("ZZZZZZZZZZ1"))
    }

    @Test
    fun `clamps oversized mergeCell ranges and out-of-range cell refs safely`() {
        val entries =
            textEntries(
                "xl/workbook.xml" to
                    """
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                              xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <sheets><sheet name="Big" sheetId="1" r:id="rId1"/></sheets>
                    </workbook>
                    """.trimIndent(),
                "xl/_rels/workbook.xml.rels" to
                    """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Type="worksheet" Target="worksheets/sheet1.xml"/>
                    </Relationships>
                    """.trimIndent(),
                "xl/worksheets/sheet1.xml" to
                    """
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData>
                        <row r="1">
                          <c r="A1" t="inlineStr"><is><t>Top</t></is></c>
                          <c r="A1048576" t="inlineStr"><is><t>Far</t></is></c>
                        </row>
                      </sheetData>
                      <mergeCells><mergeCell ref="A1:XFD1048576"/></mergeCells>
                    </worksheet>
                    """.trimIndent(),
            )

        val html = requireNotNull(renderXlsxToHtml(entries))
        assertTrue(html.contains("Top"))
        assertFalse(html.contains("Far"))
        assertTrue(html.contains("Enclave shows the first $MAX_SHEET_ROWS rows and $MAX_SHEET_COLS columns."))
    }
}
