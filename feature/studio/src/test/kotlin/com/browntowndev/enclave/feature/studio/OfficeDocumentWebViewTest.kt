package com.browntowndev.enclave.feature.studio

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OfficeDocumentWebViewTest {
    private val samplePalette =
        OfficeWebViewPalette(
            backgroundHex = "#101114",
            surfaceHex = "#1A1B20",
            surfaceSunkenHex = "#0C0D10",
            textHex = "#F4F4F5",
            textMutedHex = "#A1A1AA",
            borderHex = "#2E303A",
            accentHex = "#6366F1",
        )

    @Test
    fun `injects theme css variables immediately before head close tag`() {
        val html = "<!DOCTYPE html><html><head><title>Doc</title><style>:root{--enclave-bg:#FFFFFF;}</style></head><body><p>Hi</p></body></html>"
        val output = interceptedOfficeHtml(html, samplePalette).decodeToString()
        val baseIndex = output.indexOf("--enclave-bg:#FFFFFF;")
        val injectedIndex = output.indexOf("--enclave-bg:#101114;")
        val headCloseIndex = output.indexOf("</head>")
        assertTrue(baseIndex in 0 until injectedIndex, output)
        assertTrue(injectedIndex in 0 until headCloseIndex, output)
        assertTrue(output.contains("--enclave-accent:#6366F1;"), output)
        assertTrue(output.contains("<style>:root{--enclave-bg:#101114;"), output)
        assertTrue(output.contains("</style></head>"), output)
    }

    @Test
    fun `prepends theme style when head tag is absent`() {
        val html = "<body><p>Fragment</p></body>"
        val output = interceptedOfficeHtml(html, samplePalette).decodeToString()
        assertTrue(output.startsWith("<style>:root{--enclave-bg:#101114;"), output)
        assertTrue(output.contains("<body><p>Fragment</p></body>"), output)
    }
}
