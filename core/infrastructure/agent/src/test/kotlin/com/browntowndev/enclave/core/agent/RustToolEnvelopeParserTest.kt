package com.browntowndev.enclave.core.agent

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RustToolEnvelopeParserTest {
    @Test
    fun coerceProviderArgumentsMap_convertsMapToJsonWithGeneratedSemantics() {
        val parser = RustToolEnvelopeParser(io.mockk.mockk(relaxed = true))
        val captured = mutableListOf<List<Any?>>()
        parser.coerceProviderArgumentsDelegate = { toolName, argsJson, semantics, specs ->
            captured.add(listOf(toolName, argsJson, semantics, specs))
            FfiToolParseField(toolName, argsJson, false, emptyList())
        }

        val arguments =
            mapOf<String, Any?>(
                "text" to "hello",
                "flag" to true,
                "count" to 3,
                "ratio" to 2.5,
                "missing" to null,
                "nested" to mapOf("inner" to "value", "deep" to listOf(1, "two", false)),
                "list" to listOf(mapOf("k" to "v")),
                "other" to 'x',
            )
        val field = parser.coerceProviderArguments("web_search", arguments, listOf("web_search"))

        // Conversion semantics moved verbatim from the application facade
        // (ENC-695): primitives, null, nested recursion, else-branch
        // toString ('x' -> "x"), keys in map iteration order. Semantics and
        // specs are generated from definitions by the boundary mappers.
        val expectedJson =
            """{"text":"hello","flag":true,"count":3,"ratio":2.5,"missing":null,"nested":{"inner":"value","deep":[1,"two",false]},"list":[{"k":"v"}],"other":"x"}"""
        assertEquals(1, captured.size)
        assertEquals("web_search", captured[0][0])
        assertEquals(expectedJson, captured[0][1])
        assertNotNull(captured[0][2])
        assertTrue((captured[0][3] as List<*>).isNotEmpty())
        assertEquals(expectedJson, field.argumentsJson)
        assertEquals("web_search", field.toolName)
    }

    @Test
    fun coerceProviderArgumentsMap_emptyMapConvertsToEmptyJsonObject() {
        val parser = RustToolEnvelopeParser(io.mockk.mockk(relaxed = true))
        val capturedArgsJson = mutableListOf<String>()
        parser.coerceProviderArgumentsDelegate = { toolName, argsJson, _, _ ->
            capturedArgsJson.add(argsJson)
            FfiToolParseField(toolName, argsJson, false, emptyList())
        }

        val field = parser.coerceProviderArguments("web_search", emptyMap<String, Any?>())

        assertEquals(listOf("{}"), capturedArgsJson)
        assertEquals("{}", field.argumentsJson)
    }

    @Test
    fun parse_whenDetectFails_wrapsUnavailableError() {
        val cause = LinkageError("missing JNI symbol")
        val parser = RustToolEnvelopeParser(io.mockk.mockk(relaxed = true))
        parser.detectToolCallFormatDelegate = { _ -> throw cause }
        parser.parseToolCallsDelegate = { _, _, _, _ -> throw cause }

        val error =
            assertFailsWith<IllegalStateException> {
                parser.parse("<tool_call>{}</tool_call>")
            }

        assertEquals("Rust tool parser unavailable", error.message)
        assertSame(cause, error.cause)
    }

    @Test
    fun parse_usesDetectedFormatInOneCrossing() {
        val parser = RustToolEnvelopeParser(io.mockk.mockk(relaxed = true))
        val detected = mutableListOf<String>()
        val parsed = mutableListOf<FfiToolCallFormat>()
        parser.detectToolCallFormatDelegate = { raw ->
            detected.add(raw)
            FfiToolCallFormat.DSML
        }
        parser.parseToolCallsDelegate = { _, format, _, _ ->
            parsed.add(format)
            FfiToolParseBatch(emptyList(), emptyList(), "", "")
        }

        parser.parse("raw-envelope", listOf("web_search"))

        assertEquals(listOf("raw-envelope"), detected)
        assertEquals(listOf(FfiToolCallFormat.DSML), parsed)
    }

    @Test
    fun parse_plainTextFallsBackToXmlToolCall() {
        val parser = RustToolEnvelopeParser(io.mockk.mockk(relaxed = true))
        val parsed = mutableListOf<FfiToolCallFormat>()
        parser.detectToolCallFormatDelegate = { _ -> null }
        parser.parseToolCallsDelegate = { _, format, _, _ ->
            parsed.add(format)
            FfiToolParseBatch(emptyList(), emptyList(), "", "")
        }

        parser.parse("hello from the model")

        assertEquals(listOf(FfiToolCallFormat.XML_TOOL_CALL), parsed)
    }

    @Test
    fun hasLocalToolContract_usesDetectedFormatOnce() {
        val parser = RustToolEnvelopeParser(io.mockk.mockk(relaxed = true))
        val formats = mutableListOf<FfiToolCallFormat>()
        parser.detectToolCallFormatDelegate = { _ -> FfiToolCallFormat.CALL_BRACE }
        parser.hasLocalToolContractDelegate = { _, format, _, _ ->
            formats.add(format)
            true
        }

        assertTrue(parser.hasLocalToolContract("call:web_search{query=\"q\"}", listOf("web_search")))
        assertEquals(listOf(FfiToolCallFormat.CALL_BRACE), formats)
    }

    @Test
    fun hasLocalToolContract_plainTextDoesNotProbeFormats() {
        val parser = RustToolEnvelopeParser(io.mockk.mockk(relaxed = true))
        var probes = 0
        parser.detectToolCallFormatDelegate = { _ -> null }
        parser.hasLocalToolContractDelegate = { _, _, _, _ ->
            probes += 1
            true
        }

        assertEquals(false, parser.hasLocalToolContract("just chat"))
        assertEquals(0, probes)
    }
}
