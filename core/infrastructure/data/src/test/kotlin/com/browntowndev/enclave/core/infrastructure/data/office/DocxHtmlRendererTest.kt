package com.browntowndev.enclave.core.infrastructure.data.office

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DocxHtmlRendererTest {
    @Test
    fun `renders headings, inline formatting, lists, hyperlinks, and footnotes`() {
        val entries =
            textEntries(
                "word/styles.xml" to
                    """
                    <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:style w:type="paragraph" w:styleId="CustomTitle">
                        <w:name w:val="Normal"/>
                        <w:basedOn w:val="Heading2"/>
                      </w:style>
                      <w:style w:type="paragraph" w:styleId="Heading2">
                        <w:name w:val="heading 2"/>
                      </w:style>
                    </w:styles>
                    """.trimIndent(),
                "word/numbering.xml" to
                    """
                    <w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:abstractNum w:abstractNumId="1">
                        <w:lvl w:ilvl="0"><w:numFmt w:val="bullet"/></w:lvl>
                      </w:abstractNum>
                      <w:abstractNum w:abstractNumId="2">
                        <w:lvl w:ilvl="0"><w:numFmt w:val="decimal"/></w:lvl>
                      </w:abstractNum>
                      <w:num w:numId="10"><w:abstractNumId w:val="1"/></w:num>
                      <w:num w:numId="20"><w:abstractNumId w:val="2"/></w:num>
                    </w:numbering>
                    """.trimIndent(),
                "word/footnotes.xml" to
                    """
                    <w:footnotes xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:footnote w:id="-1" w:type="separator"><w:p><w:r><w:t>sep</w:t></w:r></w:p></w:footnote>
                      <w:footnote w:id="1"><w:p><w:r><w:t>Source note</w:t></w:r></w:p></w:footnote>
                    </w:footnotes>
                    """.trimIndent(),
                "word/document.xml" to
                    """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p><w:pPr><w:pStyle w:val="CustomTitle"/></w:pPr><w:r><w:t>Summary</w:t></w:r></w:p>
                        <w:p>
                          <w:r><w:rPr><w:b/><w:i/><w:u/><w:strike/><w:color w:val="112233"/><w:highlight w:val="yellow"/></w:rPr><w:t>Styled</w:t></w:r>
                          <w:r><w:rPr><w:vertAlign w:val="superscript"/></w:rPr><w:t>2</w:t></w:r>
                          <w:r><w:rPr><w:vertAlign w:val="subscript"/></w:rPr><w:t>n</w:t></w:r>
                          <w:r><w:rPr><w:rFonts w:ascii="Courier New"/></w:rPr><w:t>code()</w:t></w:r>
                          <w:r><w:footnoteReference w:id="1"/></w:r>
                        </w:p>
                        <w:p><w:hyperlink><w:r><w:t>Read more</w:t></w:r></w:hyperlink></w:p>
                        <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="10"/></w:numPr></w:pPr><w:r><w:t>Bullet A</w:t></w:r></w:p>
                        <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="20"/></w:numPr></w:pPr><w:r><w:t>Step 1</w:t></w:r></w:p>
                      </w:body>
                    </w:document>
                    """.trimIndent(),
            )

        val html = requireNotNull(renderDocxToHtml(entries))
        assertTrue(html.contains("<meta name=\"color-scheme\" content=\"light\">"))
        assertTrue(html.contains("--enclave-bg:#FFFFFF"))
        assertTrue(html.contains("--enclave-text:#18181B"))
        assertFalse(html.contains("prefers-color-scheme: dark"))
        assertTrue(html.contains("<h2>Summary</h2>"))
        assertTrue(html.contains("<s><u><em><strong>Styled</strong></em></u></s>"))
        assertTrue(html.contains("color:#112233"))
        assertTrue(html.contains("background-color:#FEF08A"))
        assertTrue(html.contains("<sup>2</sup>"))
        assertTrue(html.contains("<sub>n</sub>"))
        assertTrue(html.contains("<code>code()</code>"))
        assertTrue(html.contains("<span class=\"doc-link\">Read more</span>"))
        assertTrue(html.contains("<ul><li>Bullet A</li></ul>"))
        assertTrue(html.contains("<ol><li>Step 1</li></ol>"))
        assertTrue(html.contains("Source note"))
        assertFalse(html.contains("<script"))
    }

    @Test
    fun `renders table headers, gridSpan, vMerge, and cell shading`() {
        val entries =
            textEntries(
                "word/document.xml" to
                    """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:tbl>
                          <w:tr>
                            <w:trPr><w:tblHeader/></w:trPr>
                            <w:tc><w:tcPr><w:gridSpan w:val="2"/><w:shd w:fill="ABCDEF"/></w:tcPr><w:p><w:r><w:t>Header</w:t></w:r></w:p></w:tc>
                          </w:tr>
                          <w:tr>
                            <w:tc><w:tcPr><w:vMerge w:val="restart"/></w:tcPr><w:p><w:r><w:t>Merged</w:t></w:r></w:p></w:tc>
                            <w:tc><w:p><w:r><w:t>R1C2</w:t></w:r></w:p></w:tc>
                          </w:tr>
                          <w:tr>
                            <w:tc><w:tcPr><w:vMerge/></w:tcPr><w:p/></w:tc>
                            <w:tc><w:p><w:r><w:t>R2C2</w:t></w:r></w:p></w:tc>
                          </w:tr>
                        </w:tbl>
                      </w:body>
                    </w:document>
                    """.trimIndent(),
            )

        val html = requireNotNull(renderDocxToHtml(entries))
        assertTrue(html.contains("<th colspan=\"2\" style=\"background-color:#ABCDEF\">Header</th>"))
        assertTrue(html.contains("<td rowspan=\"2\">Merged</td>"))
        assertTrue(html.contains("<td>R1C2</td>"))
        assertTrue(html.contains("<td>R2C2</td>"))
    }

    @Test
    fun `embeds allowlisted png images and skips svg images`() {
        val entries =
            textEntries(
                "word/_rels/document.xml.rels" to
                    """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Type="image" Target="media/logo.png"/>
                      <Relationship Id="rId2" Type="image" Target="media/icon.svg"/>
                    </Relationships>
                    """.trimIndent(),
                "word/document.xml" to
                    """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                                xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                                xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <w:body>
                        <w:p><w:r><w:drawing><a:blip r:embed="rId1"/></w:drawing></w:r></w:p>
                        <w:p><w:r><w:drawing><a:blip r:embed="rId2"/></w:drawing></w:r></w:p>
                      </w:body>
                    </w:document>
                    """.trimIndent(),
            ) +
                mapOf(
                    "word/media/logo.png" to SAMPLE_PNG_BYTES,
                    "word/media/icon.svg" to "<svg><script>alert(1)</script></svg>".toByteArray(Charsets.UTF_8),
                )

        val html = requireNotNull(renderDocxToHtml(entries))
        assertTrue(html.contains("data:image/png;base64,"))
        assertFalse(html.contains("image/svg+xml"))
        assertFalse(html.contains("alert(1)"))
    }

    @Test
    fun `escapes html in document text and handles empty body`() {
        val xssEntries =
            textEntries(
                "word/document.xml" to
                    """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body><w:p><w:r><w:t>&lt;script&gt;alert('x')&lt;/script&gt;</w:t></w:r></w:p></w:body>
                    </w:document>
                    """.trimIndent(),
            )
        val xssHtml = requireNotNull(renderDocxToHtml(xssEntries))
        assertTrue(xssHtml.contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;"))
        assertFalse(xssHtml.contains("<script>"))

        val emptyEntries =
            textEntries(
                "word/document.xml" to
                    "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body/></w:document>",
            )
        val emptyHtml = requireNotNull(renderDocxToHtml(emptyEntries))
        assertTrue(emptyHtml.contains("This document is empty."))
        assertEquals(0, "<script".toRegex(RegexOption.IGNORE_CASE).findAll(emptyHtml).count())
    }
}
