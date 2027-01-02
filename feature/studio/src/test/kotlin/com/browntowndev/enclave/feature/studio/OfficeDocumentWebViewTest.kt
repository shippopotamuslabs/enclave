package com.browntowndev.enclave.feature.studio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OfficeDocumentWebViewTest {
    @Test
    fun `preserves html when light color scheme meta is already present`() {
        val html =
            "<!DOCTYPE html><html><head><meta name=\"color-scheme\" content=\"light\">" +
                "<title>Doc</title></head><body><p>Hi</p></body></html>"
        val output = interceptedOfficeHtml(html).decodeToString()
        assertEquals(html, output)
    }

    @Test
    fun `injects light color scheme meta before head close tag when missing`() {
        val html = "<!DOCTYPE html><html><head><title>Doc</title></head><body><p>Hi</p></body></html>"
        val output = interceptedOfficeHtml(html).decodeToString()
        assertTrue(output.contains("<meta name=\"color-scheme\" content=\"light\"></head>"), output)
        assertFalse(output.contains("prefers-color-scheme: dark"), output)
    }

    @Test
    fun `prepends light color scheme meta when head tag is absent`() {
        val html = "<body><p>Fragment</p></body>"
        val output = interceptedOfficeHtml(html).decodeToString()
        assertTrue(output.startsWith("<meta name=\"color-scheme\" content=\"light\">"), output)
        assertTrue(output.contains("<body><p>Fragment</p></body>"), output)
    }
}
