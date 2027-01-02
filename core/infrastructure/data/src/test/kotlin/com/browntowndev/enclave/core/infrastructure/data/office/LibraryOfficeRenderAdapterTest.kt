package com.browntowndev.enclave.core.infrastructure.data.office

import com.browntowndev.enclave.application.port.repository.OfficeDocumentRenderResult
import com.browntowndev.enclave.domain.model.artifact.MimeType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory

class LibraryOfficeRenderAdapterTest {
    private val adapter = LibraryOfficeRenderAdapter()

    @Test
    fun `routes docx zip even when mime type is legacy msword`() =
        runTest {
            val zip =
                buildTestZip(
                    textEntries(
                        "word/document.xml" to
                            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
                            "<w:body><w:p><w:r><w:t>Hello Enclave</w:t></w:r></w:p></w:body></w:document>",
                    ),
                )

            val result = adapter.renderToHtml(zip, "application/msword")

            assertTrue(result is OfficeDocumentRenderResult.Rendered)
            assertTrue((result as OfficeDocumentRenderResult.Rendered).html.contains("Hello Enclave"))
        }

    @Test
    fun `classifies ole2 legacy and encrypted packages`() =
        runTest {
            val ole2Header =
                byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
            assertEquals(
                OfficeDocumentRenderResult.UnsupportedLegacyFormat,
                adapter.renderToHtml(ole2Header + byteArrayOf(0, 1, 2, 3), "application/msword"),
            )
            assertEquals(
                OfficeDocumentRenderResult.PasswordProtected,
                adapter.renderToHtml(
                    ole2Header + "EncryptedPackage".toByteArray(Charsets.UTF_16LE),
                    MimeType.WORD.value,
                ),
            )
        }

    @Test
    fun `rejects corrupt bytes, xxe doctype, and zip path traversal`() =
        runTest {
            assertEquals(
                OfficeDocumentRenderResult.InvalidOrCorrupt,
                adapter.renderToHtml("not a zip".toByteArray(), MimeType.WORD.value),
            )

            val xxeZip =
                buildTestZip(
                    textEntries(
                        "word/document.xml" to
                            "<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>" +
                            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
                            "<w:body><w:p><w:r><w:t>&xxe;</w:t></w:r></w:p></w:body></w:document>",
                    ),
                )
            assertEquals(OfficeDocumentRenderResult.InvalidOrCorrupt, adapter.renderToHtml(xxeZip, MimeType.WORD.value))

            val utf16XxeXml =
                "<?xml version=\"1.0\" encoding=\"UTF-16\"?>" +
                    "<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>" +
                    "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
                    "<w:body><w:p><w:r><w:t>&xxe;</w:t></w:r></w:p></w:body></w:document>"
            val utf16XxeZip = buildTestZip(mapOf("word/document.xml" to utf16XxeXml.toByteArray(Charsets.UTF_16LE)))
            assertEquals(OfficeDocumentRenderResult.InvalidOrCorrupt, adapter.renderToHtml(utf16XxeZip, MimeType.WORD.value))

            val traversalZip =
                buildTestZip(
                    textEntries(
                        "../evil.xml" to "<x/>",
                        "word/document.xml" to
                            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body/></w:document>",
                    ),
                )
            assertEquals(OfficeDocumentRenderResult.InvalidOrCorrupt, adapter.renderToHtml(traversalZip, MimeType.WORD.value))
        }

    @Test
    fun `routes xlsx and pptx zip packages cleanly`() =
        runTest {
            val xlsxZip =
                buildTestZip(
                    textEntries(
                        "xl/workbook.xml" to
                            "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
                            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
                            "<sheets><sheet name=\"Main\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
                        "xl/_rels/workbook.xml.rels" to
                            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                            "<Relationship Id=\"rId1\" Type=\"worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
                        "xl/worksheets/sheet1.xml" to
                            "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
                            "<sheetData><row r=\"1\"><c r=\"A1\" t=\"inlineStr\"><is><t>Sales</t></is></c></row></sheetData></worksheet>",
                    ),
                )
            val xlsxResult = adapter.renderToHtml(xlsxZip, MimeType.EXCEL.value)
            assertTrue(xlsxResult is OfficeDocumentRenderResult.Rendered)
            assertTrue((xlsxResult as OfficeDocumentRenderResult.Rendered).html.contains("Sales"))

            val pptxZip =
                buildTestZip(
                    textEntries(
                        "ppt/presentation.xml" to
                            "<p:presentation xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" " +
                            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
                            "<p:sldIdLst><p:sldId id=\"256\" r:id=\"rId1\"/></p:sldIdLst></p:presentation>",
                        "ppt/_rels/presentation.xml.rels" to
                            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                            "<Relationship Id=\"rId1\" Type=\"slide\" Target=\"slides/slide1.xml\"/></Relationships>",
                        "ppt/slides/slide1.xml" to
                            "<p:sld xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" " +
                            "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">" +
                            "<p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Pitch Deck</a:t></a:r></a:p></p:txBody></p:sp>" +
                            "</p:spTree></p:cSld></p:sld>",
                    ),
                )
            val pptxResult = adapter.renderToHtml(pptxZip, MimeType.POWERPOINT.value)
            assertTrue(pptxResult is OfficeDocumentRenderResult.Rendered)
            assertTrue((pptxResult as OfficeDocumentRenderResult.Rendered).html.contains("Pitch Deck"))
        }

    @Test
    fun `rejects zip entry exceeding max entry bytes cap`() =
        runTest {
            val oversizedZip =
                buildTestZip(
                    mapOf(
                        "word/document.xml" to ByteArray(MAX_ENTRY_BYTES + 1),
                    ),
                )
            assertEquals(OfficeDocumentRenderResult.InvalidOrCorrupt, adapter.renderToHtml(oversizedZip, MimeType.WORD.value))
        }

    @Test
    fun `parses xml cleanly when factory rejects setXIncludeAware like Android Harmony`() {
        val delegate = DocumentBuilderFactory.newInstance()
        val harmonyLikeFactory =
            object : DocumentBuilderFactory() {
                override fun newDocumentBuilder(): DocumentBuilder = delegate.newDocumentBuilder()

                override fun setAttribute(
                    name: String?,
                    value: Any?,
                ) = delegate.setAttribute(name, value)

                override fun getAttribute(name: String?): Any? = delegate.getAttribute(name)

                override fun setFeature(
                    name: String?,
                    value: Boolean,
                ) = throw UnsupportedOperationException("feature unsupported on Harmony")

                override fun getFeature(name: String?): Boolean = delegate.getFeature(name)

                override fun setXIncludeAware(state: Boolean) {
                    throw UnsupportedOperationException("setXIncludeAware unsupported on Harmony")
                }

                override fun setExpandEntityReferences(expandEntityRef: Boolean) {
                    throw UnsupportedOperationException("setExpandEntityReferences unsupported on Harmony")
                }
            }
        val xml =
            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
                "<w:body><w:p><w:r><w:t>Hello Harmony</w:t></w:r></w:p></w:body></w:document>"

        val parsed = parseXmlDocument(xml.toByteArray(Charsets.UTF_8), harmonyLikeFactory)

        assertNotNull(parsed)
    }

    @Test
    fun `renders docx zip containing root directory entry`() =
        runTest {
            val zip =
                buildTestZip(
                    mapOf(
                        "./" to ByteArray(0),
                        "word/document.xml" to
                            (
                                "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
                                    "<w:body><w:p><w:r><w:t>Root Dir Ok</w:t></w:r></w:p></w:body></w:document>"
                            ).toByteArray(Charsets.UTF_8),
                    ),
                )

            val result = adapter.renderToHtml(zip, MimeType.WORD.value)

            assertTrue(result is OfficeDocumentRenderResult.Rendered)
            assertTrue((result as OfficeDocumentRenderResult.Rendered).html.contains("Root Dir Ok"))
        }
}
