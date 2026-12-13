package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SchemaPropertyTypeTest {
    @Test
    fun `primitive type is returned as declared`() {
        val property = buildJsonObject { put("type", "integer") }

        assertEquals("integer", property.resolveSchemaPropertyType())
    }

    @Test
    fun `nullable union skips null and keeps the concrete type`() {
        val property =
            buildJsonObject {
                putJsonArray("type") {
                    add(JsonPrimitive("null"))
                    add(JsonPrimitive("boolean"))
                }
            }

        assertEquals("boolean", property.resolveSchemaPropertyType())
    }

    @Test
    fun `missing type and json null type return null`() {
        assertNull(buildJsonObject { }.resolveSchemaPropertyType())
        assertNull(buildJsonObject { put("type", JsonNull) }.resolveSchemaPropertyType())
    }

    @Test
    fun `oneOf skips a branch with no type and uses the next declared type`() {
        val property =
            buildJsonObject {
                putJsonArray("oneOf") {
                    add(buildJsonObject { })
                    add(buildJsonObject { put("type", "integer") })
                }
            }

        assertEquals("integer", property.resolveSchemaPropertyType())
    }

    @Test
    fun `anyOf uses the first non-null primitive candidate`() {
        val property =
            buildJsonObject {
                putJsonArray("anyOf") {
                    add(JsonPrimitive("null"))
                    add(JsonPrimitive("string"))
                }
            }

        assertEquals("string", property.resolveSchemaPropertyType())
    }
}
