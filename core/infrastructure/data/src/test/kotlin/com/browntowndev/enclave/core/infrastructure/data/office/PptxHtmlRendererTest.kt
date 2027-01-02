package com.browntowndev.enclave.core.infrastructure.data.office

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PptxHtmlRendererTest {
    @Test
    fun `renders ordered slides with titles, bullets, table, image, and speaker notes`() {
        val entries =
            textEntries(
                "ppt/presentation.xml" to
                    """
                    <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <p:sldIdLst>
                        <p:sldId id="256" r:id="rId2"/>
                        <p:sldId id="257" r:id="rId1"/>
                      </p:sldIdLst>
                    </p:presentation>
                    """.trimIndent(),
                "ppt/_rels/presentation.xml.rels" to
                    """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Type="slide" Target="slides/slide1.xml"/>
                      <Relationship Id="rId2" Type="slide" Target="slides/slide2.xml"/>
                    </Relationships>
                    """.trimIndent(),
                "ppt/slides/_rels/slide2.xml.rels" to
                    """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rImg" Type="image" Target="../media/chart.png"/>
                      <Relationship Id="rNotes" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide" Target="../notesSlides/notesSlide1.xml"/>
                    </Relationships>
                    """.trimIndent(),
                "ppt/slides/slide2.xml" to
                    """
                    <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                           xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                           xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <p:cSld><p:spTree>
                        <p:sp>
                          <p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
                          <p:txBody><a:p><a:r><a:t>First By Order</a:t></a:r></a:p></p:txBody>
                        </p:sp>
                        <p:sp>
                          <p:txBody>
                            <a:p><a:pPr lvl="1"><a:buChar char="•"/></a:pPr><a:r><a:rPr b="1"/><a:t>&lt;Key&gt; Point</a:t></a:r></a:p>
                          </p:txBody>
                        </p:sp>
                        <p:pic><p:blipFill><a:blip r:embed="rImg"/></p:blipFill></p:pic>
                        <p:graphicFrame>
                          <a:tbl>
                            <a:tr><a:tc><a:txBody><a:p><a:r><a:t>Col A</a:t></a:r></a:p></a:txBody></a:tc></a:tr>
                            <a:tr><a:tc><a:txBody><a:p><a:r><a:t>Val 1</a:t></a:r></a:p></a:txBody></a:tc></a:tr>
                          </a:tbl>
                        </p:graphicFrame>
                      </p:spTree></p:cSld>
                    </p:sld>
                    """.trimIndent(),
                "ppt/slides/slide1.xml" to
                    """
                    <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                           xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <p:cSld><p:spTree>
                        <p:sp>
                          <p:nvSpPr><p:nvPr><p:ph type="ctrTitle"/></p:nvPr></p:nvSpPr>
                          <p:txBody><a:p><a:r><a:t>Second By Order</a:t></a:r></a:p></p:txBody>
                        </p:sp>
                      </p:spTree></p:cSld>
                    </p:sld>
                    """.trimIndent(),
                "ppt/notesSlides/notesSlide1.xml" to
                    """
                    <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                             xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <p:cSld><p:spTree>
                        <p:sp><p:txBody><a:p><a:r><a:t>Remember to pause here.</a:t></a:r></a:p></p:txBody></p:sp>
                      </p:spTree></p:cSld>
                    </p:notes>
                    """.trimIndent(),
            ) + mapOf("ppt/media/chart.png" to SAMPLE_PNG_BYTES)

        val html = requireNotNull(renderPptxToHtml(entries))
        val firstIndex = html.indexOf("First By Order")
        val secondIndex = html.indexOf("Second By Order")
        assertTrue(firstIndex in 0 until secondIndex, "slides must respect sldIdLst ordering")
        assertTrue(html.contains("Slide 1 of 2"))
        assertTrue(html.contains("Slide 2 of 2"))
        assertTrue(html.contains("<strong>&lt;Key&gt; Point</strong>"))
        assertTrue(html.contains("data:image/png;base64,"))
        assertTrue(html.contains("<th>Col A</th>"))
        assertTrue(html.contains("<td>Val 1</td>"))
        assertTrue(html.contains("<details class=\"slide-notes\"><summary>Speaker notes</summary><p>Remember to pause here.</p></details>"))
        assertFalse(html.contains("<script"))
    }
}
