package com.browntowndev.enclave.application.util

import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.domain.model.inference.ExtractDepth
import com.browntowndev.enclave.domain.model.inference.ExtractFormat
import com.browntowndev.enclave.domain.model.inference.WebExtractParams
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class ToolEnvelopeParserExtractTest {
    private val fakeCodecPort = FakeToolArgumentsCodecPort()

    @BeforeEach
    fun installFakeCodecPort() {
        ToolEnvelopeParser.codecPortProvider = { fakeCodecPort }
    }

    @AfterEach
    fun resetCodecPort() {
        ToolEnvelopeParser.codecPortProvider = null
    }

    @Test
    fun `requireSupportedTool accepts web_extract`() {
        assertDoesNotThrow { ToolEnvelopeParser.requireSupportedTool("web_extract") }
    }

    @Test
    fun `buildExtractArgumentsJson serializes urls and defaults`() {
        // Wire JSON is owned by the infrastructure codec (ENC-686); the facade
        // delegates to the installed codec port with defaulted params.
        val json =
            ToolEnvelopeParser.buildExtractArgumentsJson(
                urls = listOf("https://example.com"),
                extractDepth = null,
                format = null,
            )

        assertEquals(fakeCodecPort.encodeResult, json)
        assertEquals(
            listOf(
                WebExtractParams(
                    urls = listOf("https://example.com"),
                    extract_depth = ExtractDepth.basic,
                    format = ExtractFormat.markdown,
                ),
            ),
            fakeCodecPort.encodedParams,
        )
    }

    @Test
    fun `buildExtractArgumentsJson serializes custom extract_depth and format`() {
        val json =
            ToolEnvelopeParser.buildExtractArgumentsJson(
                urls = listOf("https://example.com", "https://example.org"),
                extractDepth = "advanced",
                format = "text",
            )

        assertEquals(fakeCodecPort.encodeResult, json)
        assertEquals(
            listOf(
                WebExtractParams(
                    urls = listOf("https://example.com", "https://example.org"),
                    extract_depth = ExtractDepth.advanced,
                    format = ExtractFormat.text,
                ),
            ),
            fakeCodecPort.encodedParams,
        )
    }

    @Test
    fun `extractRequiredUrls parses urls array from argumentsJson`() {
        val urls =
            ToolEnvelopeParser.extractRequiredUrls(
                "{\"urls\":[\"https://a.com\",\"https://b.com\"]}",
            )

        assertEquals(listOf("https://a.com", "https://b.com"), urls)
    }

    @Test
    fun `extractRequiredUrls throws on missing urls`() {
        assertFailsWith<IllegalArgumentException> {
            ToolEnvelopeParser.extractRequiredUrls("{}")
        }
    }

    @Test
    fun `extractRequiredUrls throws on empty urls`() {
        assertFailsWith<IllegalArgumentException> {
            ToolEnvelopeParser.extractRequiredUrls("{\"urls\":[]}")
        }
    }
}