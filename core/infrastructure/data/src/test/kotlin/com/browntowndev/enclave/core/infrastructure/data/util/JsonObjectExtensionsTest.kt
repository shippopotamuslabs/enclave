package com.browntowndev.enclave.core.infrastructure.data.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Spec tests for the shared [stringOrNull] definition (ENC-791). */
class JsonObjectExtensionsTest {
    private fun obj(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun `stringOrNull returns string content`() {
        assertEquals("hello", obj("""{"a": "hello"}""").stringOrNull("a"))
    }

    @Test
    fun `stringOrNull returns null for missing key and JsonNull`() {
        assertNull(obj("""{"a": "hello"}""").stringOrNull("b"))
        assertNull(obj("""{"a": null}""").stringOrNull("a"))
    }

    @Test
    fun `stringOrNull returns null for object and array values`() {
        assertNull(obj("""{"a": {"b": 1}}""").stringOrNull("a"))
        assertNull(obj("""{"a": [1, 2]}""").stringOrNull("a"))
    }

    @Test
    fun `stringOrNull returns the content of number and boolean primitives`() {
        assertEquals("42", obj("""{"a": 42}""").stringOrNull("a"))
        assertEquals("true", obj("""{"a": true}""").stringOrNull("a"))
    }
}
