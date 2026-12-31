package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolArgumentsJsonNormalizerTest {
    private fun normalizedObject(
        schema: ToolSchema,
        json: String,
    ): kotlinx.serialization.json.JsonObject =
        Json
            .parseToJsonElement(ToolArgumentsJsonNormalizer.normalize(schema, json))
            .jsonObject

    private val booleanFieldSchema =
        ToolSchema.fromFullSchema(
            """{"type":"object","properties":{"artifactId":{"type":"string"},"blocks":{"type":"array"},"isComplete":{"type":"boolean"}},"required":["artifactId"]}""",
        )

    @Test
    fun `coerces string false to boolean for isComplete`() {
        val json = """{"artifactId":"art-1","blocks":[],"isComplete":"false"}"""
        val normalized = normalizedObject(booleanFieldSchema, json)

        assertEquals("false", normalized["isComplete"]!!.jsonPrimitive.content)
        assertFalse(normalized["isComplete"]!!.jsonPrimitive.isString)
    }

    @Test
    fun `coerces string true to boolean for isComplete`() {
        val json = """{"artifactId":"art-1","blocks":[],"isComplete":"true"}"""
        val normalized = normalizedObject(booleanFieldSchema, json)

        assertEquals("true", normalized["isComplete"]!!.jsonPrimitive.content)
        assertFalse(normalized["isComplete"]!!.jsonPrimitive.isString)
    }

    @Test
    fun `x_user_tweets schema treats only username as required`() {
        assertEquals(listOf("username"), ToolDefinition.X_USER_TWEETS.schema.required)
    }

    @Test
    fun `drops blank optional next_token for x_user_tweets`() {
        val json = """{"username":"elonmusk","next_token":""}"""
        val normalized = normalizedObject(ToolDefinition.X_USER_TWEETS.schema, json)

        assertFalse(normalized.containsKey("next_token"), "blank optional string must be dropped")
        assertEquals("elonmusk", normalized["username"]!!.jsonPrimitive.contentOrNull)
    }

    @Test
    fun `coerces string booleans for x search filter flags`() {
        val json = """{"keywords":["android"],"has_geo":"true","has_media":"false"}"""
        val normalized = normalizedObject(ToolDefinition.X_SEARCH.schema, json)

        assertEquals("true", normalized["has_geo"]!!.jsonPrimitive.content)
        assertEquals("false", normalized["has_media"]!!.jsonPrimitive.content)
        assertTrue(!normalized["has_geo"]!!.jsonPrimitive.isString)
        assertTrue(!normalized["has_media"]!!.jsonPrimitive.isString)
    }
}
