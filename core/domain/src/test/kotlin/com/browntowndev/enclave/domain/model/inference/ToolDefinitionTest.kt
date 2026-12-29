package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolDefinitionTest {
    private val nullableSchemaJson =
        """
        {
          "type": "object",
          "properties": {
            "title": {
              "type": "string"
            },
            "author": {
              "type": ["string", "null"]
            }
          },
          "required": ["title"]
        }
        """.trimIndent()

    @Test
    fun `nullable schema types are rendered safely for LiteRT native examples`() {
        withSchemaProviderCleared {
            val tool =
                ToolDefinition(
                    name = "nullable_tool",
                    description = "Tool used to verify nullable schema handling",
                    parametersClass = StartArtifactParams::class,
                    schemaOverride = ToolSchema.fromFullSchema(nullableSchemaJson),
                )

            assertEquals(
                """call:nullable_tool{title: <|"|>...<|"|>, author: <|"|>...<|"|>}""",
                tool.toExample(ToolCallStrategy.LITE_RT_NATIVE),
            )
        }
    }

    @Test
    fun `nullable schema types are rendered safely for JSON envelope examples`() {
        withSchemaProviderCleared {
            val tool =
                ToolDefinition(
                    name = "nullable_tool",
                    description = "Tool used to verify nullable schema handling",
                    parametersClass = StartArtifactParams::class,
                    schemaOverride = ToolSchema.fromFullSchema(nullableSchemaJson),
                )

            assertEquals(
                """<tool_call>{"name":"nullable_tool","arguments":{"title":"...","author":"..."}}</tool_call>""",
                tool.toExample(ToolCallStrategy.JSON_XML_ENVELOPE),
            )
        }
    }

    @Test
    fun `catalogEntry exposes compact projection with disclosure metadata for preloaded tools`() {
        val entry = ToolDefinition.WEB_SEARCH.catalogEntry()

        assertEquals("web_search", entry.name)
        assertEquals(ToolDefinition.WEB_SEARCH.description, entry.description)
        assertEquals(ToolDisclosureMode.PRELOADED, entry.disclosureMode)
        assertTrue(entry.requiredArguments.any { it.name == "query" && it.type == "string" })
    }

    @Test
    fun `READ_CONTEXT_REFERENCE is deferred and discoverable via search_tools`() {
        val tool = ToolDefinition.READ_CONTEXT_REFERENCE

        assertEquals(ToolDisclosureMode.DISCLOSE_ON_DEMAND, tool.disclosureMode)
        assertTrue(tool.supportsLazyDisclosure)
        assertEquals(ToolDisclosureMode.DISCLOSE_ON_DEMAND, tool.catalogEntry().disclosureMode)
        assertTrue(tool.description.startsWith("[RARE]"))
        assertTrue(tool.description.contains("tool-schema-"))
        assertTrue(tool.description.contains("search_chat_history"))
        assertTrue(tool.description.contains("web_search"))
        assertTrue(tool.description.contains("tool_discovery_tool"))
    }

    @Test
    fun `catalogEntry marks deferred tools as disclose on demand`() {
        val entry = ToolDefinition.APPEND_BLOCKS.catalogEntry()

        assertEquals("append_blocks", entry.name)
        assertEquals(ToolDefinition.APPEND_BLOCKS.description, entry.description)
        assertEquals(ToolDisclosureMode.DISCLOSE_ON_DEMAND, entry.disclosureMode)
        assertTrue(
            entry.requiredArguments.any { it.name == "artifactId" } ||
                entry.optionalArguments.isNotEmpty(),
        )
    }

    @Test
    fun `SEARCH_TOOLS is preloaded and not lazily disclosable`() {
        val tool = ToolDefinition.SEARCH_TOOLS

        assertEquals("tool_discovery_tool", tool.name)
        assertEquals(ToolDisclosureMode.PRELOADED, tool.disclosureMode)
        assertEquals(false, tool.supportsLazyDisclosure)
        assertTrue(tool.description.contains("Search hidden tool metadata"))
        assertTrue(tool.description.contains("Never use to look up facts"))
        assertTrue(tool.description.contains("decide whether web_search is needed"))

        val entry = tool.catalogEntry()
        assertEquals(ToolDisclosureMode.PRELOADED, entry.disclosureMode)
        assertTrue(entry.requiredArguments.any { it.name == "capability" })
        assertEquals(listOf("discovery"), entry.categoryTags)
    }

    @Test
    fun `every ALL_TOOLS tool carries its declared category tags`() {
        // ENC-985: categories live on each ToolDefinition; this pins the exact
        // membership the deleted ToolCategoryTags map used to produce.
        val expected =
            mapOf(
                "tool_discovery_tool" to listOf("discovery"),
                "web_search" to listOf("web"),
                "web_extract" to listOf("web"),
                "search_chat_history" to listOf("memory"),
                "search_chat" to listOf("memory"),
                "get_message_context" to listOf("memory"),
                "manage_memories" to listOf("memory"),
                "read_context_reference" to listOf("context"),
                "start_artifact" to listOf("artifact"),
                "append_blocks" to listOf("artifact"),
                "search_current_artifact" to listOf("artifact"),
                "search_x_recent" to listOf("x"),
                "x_get_thread" to listOf("x", "x_companion"),
                "x_trending" to listOf("x", "x_companion"),
                "x_user_tweets" to listOf("x", "x_companion"),
                "x_mention_search" to listOf("x", "x_companion"),
                "attached_image_inspect" to listOf("vision"),
                "generate_image" to listOf("media"),
                "generate_video" to listOf("media"),
                "generate_music" to listOf("media"),
                "search_library" to listOf("library"),
                "list_library_documents" to listOf("library"),
                "attach_library_document" to listOf("library"),
            ) + ToolDefinition.CODING_TOOL_NAMES.associateWith { listOf("coding") }

        assertEquals(expected.keys, ToolDefinition.ALL_TOOLS.map { it.name }.toSet())
        ToolDefinition.ALL_TOOLS.forEach { tool ->
            assertEquals(expected.getValue(tool.name), tool.catalogEntry().categoryTags, "${tool.name} category tags")
        }
    }

    @Test
    fun `named family name sets on ToolDefinition match their members`() {
        // ENC-985: the sets are derived by filtering ALL_TOOLS on each tool's
        // declared categories; these literal pins are the membership contract.
        assertEquals(setOf("web_search", "web_extract"), ToolDefinition.WEB_TOOL_NAME_SET)
        assertEquals(
            setOf("search_x_recent", "x_get_thread", "x_trending", "x_user_tweets", "x_mention_search"),
            ToolDefinition.X_TOOL_NAME_SET,
        )
        assertEquals(
            setOf("x_get_thread", "x_trending", "x_user_tweets", "x_mention_search"),
            ToolDefinition.X_COMPANION_TOOL_NAME_SET,
        )
        assertFalse(
            "search_x_recent" in ToolDefinition.X_COMPANION_TOOL_NAME_SET,
            "X_SEARCH carries only the X category, so it is excluded from the companion set by construction",
        )
        assertEquals(
            setOf("search_chat_history", "search_chat", "get_message_context", "manage_memories"),
            ToolDefinition.MEMORY_TOOL_NAME_SET,
        )
        assertEquals(
            setOf("generate_image", "generate_video", "generate_music"),
            ToolDefinition.MEDIA_TOOL_NAME_SET,
        )
        assertEquals(
            ToolDefinition.CODING_TOOL_NAME_SET - setOf("start_coding_session", "stop_coding_session"),
            ToolDefinition.EXECUTOR_BACKED_CODING_TOOL_NAME_SET,
        )
    }

    @Test
    fun `WEB_SEARCH directs models to call it without discovery`() {
        val tool = ToolDefinition.WEB_SEARCH

        assertTrue(tool.description.contains("current or explicitly requested online information"))
        assertTrue(tool.description.contains("Use directly without tool_discovery_tool"))
    }

    @Test
    fun `web_extract constant has correct name and description`() {
        assertEquals("web_extract", ToolDefinition.WEB_EXTRACT.name)
        assertTrue(
            ToolDefinition.WEB_EXTRACT.description.contains("extract", ignoreCase = true),
            "Description should mention extracting content from URLs",
        )
        assertTrue(
            ToolDefinition.WEB_EXTRACT.description.contains("URL", ignoreCase = true),
            "Description should mention URLs",
        )
    }

    @Test
    fun `web_extract parameters schema requires urls array`() {
        val schema = Json.parseToJsonElement(ToolDefinition.WEB_EXTRACT.parametersJson).jsonObject

        val properties = schema["properties"]!!.jsonObject
        assertTrue(properties.containsKey("urls"), "Schema should have 'urls' property")

        val urlsProp = properties["urls"]!!.jsonObject
        assertEquals("array", urlsProp["type"]!!.jsonPrimitive.content, "urls property should be type array")

        val required = schema["required"]!!.jsonArray
        val requiredList = required.map { it.jsonPrimitive.content }
        assertTrue(requiredList.contains("urls"), "urls should be in required list")
    }

    @Test
    fun `web_extract parameters schema has required extract_depth and format properties`() {
        val schema = Json.parseToJsonElement(ToolDefinition.WEB_EXTRACT.parametersJson).jsonObject

        val properties = schema["properties"]!!.jsonObject
        assertTrue(properties.containsKey("extract_depth"), "Schema should have 'extract_depth' property")
        assertTrue(properties.containsKey("format"), "Schema should have 'format' property")

        val required = schema["required"]!!.jsonArray
        val requiredList = required.map { it.jsonPrimitive.content }
        assertTrue(requiredList.contains("extract_depth"), "extract_depth should be required for strict mode compatibility")
        assertTrue(requiredList.contains("format"), "format should be required for strict mode compatibility")
    }

    @Test
    fun `web_extract format enum includes markdown and text`() {
        val schema = Json.parseToJsonElement(ToolDefinition.WEB_EXTRACT.parametersJson).jsonObject
        val properties = schema["properties"]!!.jsonObject
        val formatProp = properties["format"]!!.jsonObject
        val enum = formatProp["enum"]!!.jsonArray

        val enumValues = enum.map { it.jsonPrimitive.content }
        assertTrue(enumValues.contains("markdown"), "format enum should include 'markdown'")
        assertTrue(enumValues.contains("text"), "format enum should include 'text'")
    }

    @Test
    fun `web_extract extract_depth enum includes basic and advanced`() {
        val schema = Json.parseToJsonElement(ToolDefinition.WEB_EXTRACT.parametersJson).jsonObject
        val properties = schema["properties"]!!.jsonObject
        val extractDepthProp = properties["extract_depth"]!!.jsonObject
        val enum = extractDepthProp["enum"]!!.jsonArray

        val enumValues = enum.map { it.jsonPrimitive.content }
        assertTrue(enumValues.contains("basic"), "extract_depth enum should include 'basic'")
        assertTrue(enumValues.contains("advanced"), "extract_depth enum should include 'advanced'")
    }

    @Test
    fun `search_chat_history constant has correct name and description`() {
        assertEquals("search_chat_history", ToolDefinition.SEARCH_CHAT_HISTORY.name)
        assertTrue(
            ToolDefinition.SEARCH_CHAT_HISTORY.description.contains("past", ignoreCase = true),
            "Description should mention past conversations",
        )
    }

    @Test
    fun `search_chat_history parameters schema requires queries array`() {
        val schema = Json.parseToJsonElement(ToolDefinition.SEARCH_CHAT_HISTORY.parametersJson).jsonObject
        val properties = schema["properties"]!!.jsonObject
        assertTrue(properties.containsKey("queries"), "Schema should have 'queries' property")

        val queriesProp = properties["queries"]!!.jsonObject
        assertEquals("array", queriesProp["type"]!!.jsonPrimitive.content, "queries property should be type array")

        val required = schema["required"]!!.jsonArray
        val requiredList = required.map { it.jsonPrimitive.content }
        assertTrue(requiredList.contains("queries"), "queries should be in required list")
    }

    @Test
    fun `search_chat constant has correct name and description`() {
        assertEquals("search_chat", ToolDefinition.SEARCH_CHAT.name)
        assertTrue(
            ToolDefinition.SEARCH_CHAT.description.contains("chat", ignoreCase = true),
            "Description should mention chat",
        )
    }

    @Test
    fun `search_chat parameters schema requires chat_id and query`() {
        val schema = Json.parseToJsonElement(ToolDefinition.SEARCH_CHAT.parametersJson).jsonObject
        val properties = schema["properties"]!!.jsonObject
        assertTrue(properties.containsKey("chat_id"), "Schema should have 'chat_id' property")
        assertTrue(properties.containsKey("query"), "Schema should have 'query' property")

        val required = schema["required"]!!.jsonArray
        val requiredList = required.map { it.jsonPrimitive.content }
        assertTrue(requiredList.contains("chat_id"), "chat_id should be in required list")
        assertTrue(requiredList.contains("query"), "query should be in required list")
    }

    @Test
    fun `get_message_context constant has correct name and description`() {
        assertEquals("get_message_context", ToolDefinition.GET_MESSAGE_CONTEXT.name)
        assertTrue(
            ToolDefinition.GET_MESSAGE_CONTEXT.description.contains("context", ignoreCase = true),
            "Description should mention context",
        )
    }

    @Test
    fun `get_message_context parameters schema requires message_id`() {
        val schema = Json.parseToJsonElement(ToolDefinition.GET_MESSAGE_CONTEXT.parametersJson).jsonObject
        val properties = schema["properties"]!!.jsonObject
        assertTrue(properties.containsKey("message_id"), "Schema should have 'message_id' property")
        assertTrue(properties.containsKey("before"), "Schema should have 'before' property")
        assertTrue(properties.containsKey("after"), "Schema should have 'after' property")

        val required = schema["required"]!!.jsonArray
        val requiredList = required.map { it.jsonPrimitive.content }
        assertTrue(requiredList.contains("message_id"), "message_id should be in required list")
    }

    @Test
    fun `append_blocks schema and examples use camelCase artifact keys`() {
        val schema = Json.parseToJsonElement(ToolDefinition.APPEND_BLOCKS.parametersJson).jsonObject
        val properties = schema["properties"]!!.jsonObject
        assertTrue(properties.containsKey("artifactId"), "Schema should have 'artifactId' property")
        assertTrue(properties.containsKey("isComplete"), "Schema should have 'isComplete' property")
        assertTrue(!properties.containsKey("artifact_id"), "Schema should not advertise 'artifact_id'")
        assertTrue(!properties.containsKey("is_complete"), "Schema should not advertise 'is_complete'")

        val required = schema["required"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue(required.contains("artifactId"), "artifactId should be in required list")

        assertTrue(
            ToolDefinition.APPEND_BLOCKS.toExample(ToolCallStrategy.JSON_XML_ENVELOPE).contains("artifactId"),
            "JSON envelope example should steer artifactId",
        )
        assertTrue(
            ToolDefinition.APPEND_BLOCKS.toExample(ToolCallStrategy.LITE_RT_NATIVE).contains("artifactId"),
            "LiteRT native example should steer artifactId",
        )
    }

    // Argument encode/decode round-trips moved to the infrastructure codec
    // tests (ToolArgumentsCodecTest, ENC-686); domain keeps schema tests.

    private inline fun <T> withSchemaProviderCleared(block: () -> T): T {
        val previousProvider = ToolDefinition.schemaProvider
        ToolDefinition.schemaProvider = null
        return try {
            block()
        } finally {
            ToolDefinition.schemaProvider = previousProvider
        }
    }
}
