package com.browntowndev.enclave.domain.model.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LibraryItemTitlePolicyTest {
    @Test
    fun titleFor_htmlUsesTitleElement() {
        val html = "<html><head><title>  Quarterly &amp; Results </title></head><body>x</body></html>"

        val title = LibraryItemTitlePolicy.titleFor(html.toByteArray(), "text/html", "page.html")

        assertEquals("Quarterly & Results", title)
    }

    @Test
    fun titleFor_pdfUsesLiteralTitle() {
        val pdf = "%PDF-1.7\n<< /Title (Annual Report 2026) /Pages 2 0 R >>"

        val title = LibraryItemTitlePolicy.titleFor(pdf.toByteArray(), "application/pdf", "report.pdf")

        assertEquals("Annual Report 2026", title)
    }

    @Test
    fun titleFor_officeUsesCoreProperties() {
        val zip = officeZip("<cp:coreProperties xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>Budget Plan</dc:title></cp:coreProperties>")

        val title =
            LibraryItemTitlePolicy.titleFor(
                zip,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "budget.docx",
            )

        assertEquals("Budget Plan", title)
    }

    @Test
    fun titleFor_unknownKindReturnsNull() {
        assertNull(LibraryItemTitlePolicy.titleFor("plain".toByteArray(), "application/octet-stream", "data.bin"))
        assertNull(LibraryItemTitlePolicy.titleFor("<html></html>".toByteArray(), "text/html", "page.html"))
    }

    private fun officeZip(coreXml: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("docProps/core.xml"))
            zip.write(coreXml.toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write("<w:document/>".toByteArray())
            zip.closeEntry()
        }
        return out.toByteArray()
    }
}
