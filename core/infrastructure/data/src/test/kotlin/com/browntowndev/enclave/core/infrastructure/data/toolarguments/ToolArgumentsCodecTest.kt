package com.browntowndev.enclave.core.infrastructure.data.toolarguments

import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.AppendBlocksParams
import com.browntowndev.enclave.domain.model.inference.CodingSessionStatusParams
import com.browntowndev.enclave.domain.model.inference.EditFileParams
import com.browntowndev.enclave.domain.model.inference.ExtractDepth
import com.browntowndev.enclave.domain.model.inference.ExtractFormat
import com.browntowndev.enclave.domain.model.inference.FindingCategory
import com.browntowndev.enclave.domain.model.inference.GenerateArtifactParams
import com.browntowndev.enclave.domain.model.inference.GenerateImageToolParams
import com.browntowndev.enclave.domain.model.inference.ListConversationsParams
import com.browntowndev.enclave.domain.model.inference.ListProcessesParams
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ReadConversationParams
import com.browntowndev.enclave.domain.model.inference.ReadFileParams
import com.browntowndev.enclave.domain.model.inference.ReadFindingsParams
import com.browntowndev.enclave.domain.model.inference.ReadProcessLogParams
import com.browntowndev.enclave.domain.model.inference.RecordFindingParams
import com.browntowndev.enclave.domain.model.inference.RunCommandParams
import com.browntowndev.enclave.domain.model.inference.SearchChatHistoryParams
import com.browntowndev.enclave.domain.model.inference.SetCodingTodosParams
import com.browntowndev.enclave.domain.model.inference.StartArtifactParams
import com.browntowndev.enclave.domain.model.inference.StartCodingSessionParams
import com.browntowndev.enclave.domain.model.inference.StopCodingSessionParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.WebExtractParams
import com.browntowndev.enclave.domain.model.inference.WebSearchParams
import com.browntowndev.enclave.domain.model.inference.XSearchParams
import com.browntowndev.enclave.domain.model.inference.XUserTweetsParams
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolArgumentsCodecTest {
    // Cases moved from domain ToolCallRequestTest (ENC-686): domain no longer decodes.

    @Test
    fun `decode deserializes valid JSON`() {
        val params =
            ToolArgumentsCodec.decode(
                ToolDefinition.WEB_SEARCH.name,
                """{"query": "test query"}""",
            ) as WebSearchParams

        assertEquals("test query", params.query)
    }

    @Test
    fun `decode throws SerializationException for invalid JSON`() {
        assertThrows(SerializationException::class.java) {
            ToolArgumentsCodec.decode(ToolDefinition.WEB_SEARCH.name, """{"invalid": "json"}""")
        }
    }

    @Test
    fun `decode handles unknown tool name via IllegalArgumentException`() {
        val thrown =
            assertThrows(IllegalArgumentException::class.java) {
                ToolArgumentsCodec.decode("unknown_tool", "{}")
            }

        assertEquals("Unknown tool: unknown_tool", thrown.message)
    }

    @Test
    fun `decode handles partial or malformed JSON via SerializationException`() {
        assertThrows(SerializationException::class.java) {
            ToolArgumentsCodec.decode(ToolDefinition.WEB_SEARCH.name, """{"query": "truncated...""")
        }
    }

    @Test
    fun `decode(request) returns supplied parameters without decoding`() {
        val supplied = WebSearchParams(query = "already decoded")
        val request =
            ToolCallRequest(
                toolName = ToolDefinition.WEB_SEARCH.name,
                argumentsJson = """{"query": "ignored"}""",
                provider = "OPENAI",
                modelType = ModelType.DEFAULT,
                parameters = supplied,
            )

        assertEquals(supplied, ToolArgumentsCodec.decode(request))
    }

    @Test
    fun `decode(request) decodes argumentsJson when parameters null`() {
        val request =
            ToolCallRequest(
                toolName = ToolDefinition.WEB_SEARCH.name,
                argumentsJson = """{"query": "from json"}""",
                provider = "OPENAI",
                modelType = ModelType.DEFAULT,
                chatId = ChatId("chat-1"),
            )

        assertEquals(WebSearchParams("from json"), ToolArgumentsCodec.decode(request))
    }

    // Round-trips moved from domain ToolDefinitionTest / ToolDefinitionXSearchTest.

    @Test
    fun `search_chat_history round-trip`() {
        val params = SearchChatHistoryParams(queries = listOf("android", "kotlin"))
        val json = ToolArgumentsCodec.encode(params)
        val decoded = ToolArgumentsCodec.decode(ToolDefinition.SEARCH_CHAT_HISTORY.name, json)

        assertEquals(params, decoded)
    }

    @Test
    fun `web_extract round-trip`() {
        val params =
            WebExtractParams(
                urls = listOf("https://example.com"),
                extract_depth = ExtractDepth.advanced,
                format = ExtractFormat.markdown,
            )
        val json = ToolArgumentsCodec.encode(params)
        val decoded = ToolArgumentsCodec.decode(ToolDefinition.WEB_EXTRACT.name, json)

        assertEquals(params, decoded)
    }

    @Test
    fun `X_SEARCH parameters encode and decode round-trip`() {
        val params = XSearchParams(query = "test query")
        val json = ToolArgumentsCodec.encode(params)
        val decoded = ToolArgumentsCodec.decode(ToolDefinition.X_SEARCH.name, json)

        assertEquals(params, decoded)
    }

    // Profile-analysis decode cases moved from ProfileAnalysisToolDefinitionTest (PP-105..108).

    @Test
    fun `PP-105 ListConversationsParams decodes from JSON`() {
        val params =
            ToolArgumentsCodec.decode("list_conversations", """{"page":2,"page_size":10}""")
                as ListConversationsParams
        assertEquals(2, params.page)
        assertEquals(10, params.page_size)
    }

    @Test
    fun `PP-106 ReadConversationParams decodes from JSON`() {
        val params =
            ToolArgumentsCodec.decode("read_conversation", """{"conversation_id":"abc123","page":3}""")
                as ReadConversationParams
        assertEquals("abc123", params.conversation_id)
        assertEquals(3, params.page)
    }

    @Test
    fun `PP-107 RecordFindingParams decodes category enum`() {
        val params =
            ToolArgumentsCodec.decode("record_finding", """{"content":"test","category":"PATTERN"}""")
                as RecordFindingParams
        assertEquals(FindingCategory.PATTERN, params.category)
    }

    @Test
    fun `PP-108 ReadFindingsParams defaults category to null`() {
        val params = ToolArgumentsCodec.decode("read_findings", "{}") as ReadFindingsParams
        assertNull(params.category)
    }

    // Normalizer integration cases moved from ToolArgumentsJsonNormalizerTest.

    @Test
    fun `coerces string false to boolean for append_blocks isComplete`() {
        val json = """{"artifactId":"art-1","blocks":[],"isComplete":"false"}"""
        val decoded =
            ToolArgumentsCodec.decode(ToolDefinition.APPEND_BLOCKS.name, json) as AppendBlocksParams

        assertFalse(decoded.isComplete)
        assertEquals("art-1", decoded.artifactId)
    }

    @Test
    fun `coerces string true to boolean for append_blocks isComplete`() {
        val json = """{"artifactId":"art-1","blocks":[],"isComplete":"true"}"""
        val decoded =
            ToolArgumentsCodec.decode(ToolDefinition.APPEND_BLOCKS.name, json) as AppendBlocksParams

        assertTrue(decoded.isComplete)
    }

    @Test
    fun `x_user_tweets defaults max_results to 10`() {
        val decoded =
            ToolArgumentsCodec.decode(
                ToolDefinition.X_USER_TWEETS.name,
                """{"username":"elonmusk"}""",
            ) as XUserTweetsParams

        assertEquals(10, decoded.max_results)
    }

    @Test
    fun `drops blank optional next_token for x_user_tweets`() {
        val decoded =
            ToolArgumentsCodec.decode(
                ToolDefinition.X_USER_TWEETS.name,
                """{"username":"elonmusk","next_token":""}""",
            ) as XUserTweetsParams

        assertNull(decoded.next_token)
    }

    @Test
    fun `drops string null optional for x_user_tweets`() {
        val decoded =
            ToolArgumentsCodec.decode(
                ToolDefinition.X_USER_TWEETS.name,
                """{"username":"elonmusk","next_token":"null"}""",
            ) as XUserTweetsParams

        assertNull(decoded.next_token)
    }

    @Test
    fun `coerces string booleans for x search filter flags`() {
        val json = """{"keywords":["android"],"has_geo":"true","has_media":"false"}"""
        val decoded = ToolArgumentsCodec.decode(ToolDefinition.X_SEARCH.name, json) as XSearchParams

        assertTrue(decoded.has_geo)
        assertFalse(decoded.has_media)
    }

    @Test
    fun `tolerates unknown keys`() {
        val decoded =
            ToolArgumentsCodec.decode(
                ToolDefinition.WEB_SEARCH.name,
                """{"query":"q","unknown_extra":123}""",
            ) as WebSearchParams

        assertEquals("q", decoded.query)
    }

    @Test
    fun `coerces null numeric input to default`() {
        val decoded =
            ToolArgumentsCodec.decode(
                ToolDefinition.X_USER_TWEETS.name,
                """{"username":"elonmusk","max_results":null}""",
            ) as XUserTweetsParams

        assertEquals(10, decoded.max_results)
    }

    // Encode shape: encodeDefaults=true, explicitNulls=false (former domain schema).

    @Test
    fun `web_extract encode includes defaults`() {
        val json = ToolArgumentsCodec.encode(WebExtractParams(urls = listOf("https://example.com")))
        val obj = Json.parseToJsonElement(json).jsonObject

        assertEquals("basic", obj["extract_depth"]!!.jsonPrimitive.content)
        assertEquals("markdown", obj["format"]!!.jsonPrimitive.content)
    }

    @Test
    fun `search_chat_history encode omits explicit null query`() {
        val json = ToolArgumentsCodec.encode(SearchChatHistoryParams(queries = listOf("a")))
        val obj = Json.parseToJsonElement(json).jsonObject

        assertTrue(obj.containsKey("queries"))
        assertFalse(obj.containsKey("query"), "explicitNulls=false must omit null query")
    }

    @Test
    fun `append_blocks encode uses camelCase keys`() {
        val params = AppendBlocksParams(artifactId = "test-uuid-123", blocks = emptyList(), isComplete = true)
        val json = ToolArgumentsCodec.encode(params)
        val obj = Json.parseToJsonElement(json).jsonObject

        assertEquals("test-uuid-123", obj["artifactId"]?.jsonPrimitive?.content, "CL-TR-08 artifactId")
        assertNull(obj["artifact_id"], "CL-TR-08 no artifact_id key")
        assertEquals("true", obj["isComplete"]?.jsonPrimitive?.content)
    }

    @Test
    fun `start_artifact encode omits null author`() {
        val json = ToolArgumentsCodec.encode(StartArtifactParams(title = "Doc"))
        val obj = Json.parseToJsonElement(json).jsonObject

        assertEquals("Doc", obj["title"]!!.jsonPrimitive.content)
        assertFalse(obj.containsKey("author"))
    }

    @Test
    fun `finding category wire spelling is enum name`() {
        val params = RecordFindingParams(content = "c", category = FindingCategory.SYNTHESIS)
        val json = ToolArgumentsCodec.encode(params)
        val obj = Json.parseToJsonElement(json).jsonObject

        assertEquals("SYNTHESIS", obj["category"]!!.jsonPrimitive.content)
        assertEquals(
            params,
            ToolArgumentsCodec.decode("record_finding", json),
        )
    }

    @Test
    fun `generate_image params round-trip through codec`() {
        val params = GenerateImageToolParams(prompt = "a sunset", aspect_ratio = "16:9", quality = "hd", count = 2)
        val json = ToolArgumentsCodec.encode(params)

        assertEquals(params, ToolArgumentsCodec.decode(ToolDefinition.GENERATE_IMAGE.name, json))
    }

    @Test
    fun `search_tools and read_context_reference round-trip`() {
        val searchTools =
            com.browntowndev.enclave.domain.model.inference
                .SearchToolsParams(capability = "generate an image", limit = 3)
        assertEquals(
            searchTools,
            ToolArgumentsCodec.decode(
                ToolDefinition.SEARCH_TOOLS.name,
                ToolArgumentsCodec.encode(searchTools),
            ),
        )
        val readContext =
            com.browntowndev.enclave.domain.model.inference
                .ReadContextReferenceParams(reference_id = "ref-1")
        assertEquals(
            readContext,
            ToolArgumentsCodec.decode(
                ToolDefinition.READ_CONTEXT_REFERENCE.name,
                ToolArgumentsCodec.encode(readContext),
            ),
        )
    }

    // GenerateArtifactParams: not registered in ALL_TOOLS; wire spelling of
    // targetFormat is the MimeType enum name and content key stays "content".

    @Test
    fun `generate artifact decode preserves MimeType name spelling and content key`() {
        val decoded =
            ToolArgumentsCodec.decodeGenerateArtifactArguments(
                """{"targetFormat":"WORD","title":"Report","content":"# Hi"}""",
            )

        assertEquals(MimeType.WORD, decoded.targetFormat)
        assertEquals("Report", decoded.title)
        assertEquals("# Hi", decoded.content)
    }

    @Test
    fun `generate artifact decode defaults targetFormat to PDF`() {
        val decoded =
            ToolArgumentsCodec.decodeGenerateArtifactArguments("""{"title":"T","content":"C"}""")

        assertEquals(MimeType.PDF, decoded.targetFormat)
    }

    @Test
    fun `generate artifact encode uses enum name and content key`() {
        val params =
            GenerateArtifactParams(targetFormat = MimeType.WORD, title = "Report", content = "Body")
        val json = ToolArgumentsCodec.encodeGenerateArtifactArguments(params)
        val obj = Json.parseToJsonElement(json).jsonObject

        assertEquals("WORD", obj["targetFormat"]!!.jsonPrimitive.content)
        assertEquals("Body", obj["content"]!!.jsonPrimitive.content)
        assertEquals(params, ToolArgumentsCodec.decode(ToolArgumentsCodec.GENERATE_ARTIFACT_TOOL_NAME, json))
    }

    @Test
    fun `decode run_command drops a hallucinated session id`() {
        val params =
            ToolArgumentsCodec.decode(
                ToolDefinition.RUN_COMMAND.name,
                """{"command":"ls -la","session_id":"s-1","chat_id":"c-1"}""",
            ) as RunCommandParams

        assertEquals("ls -la", params.command)
        assertNull(params.timeout_ms)
        val encoded = ToolArgumentsCodec.encode(params)
        assertFalse(encoded.contains("session_id"))
        assertFalse(encoded.contains("chat_id"))
    }

    @Test
    fun `decode coding tools round-trip representative arguments`() {
        val start =
            ToolArgumentsCodec.decode(
                ToolDefinition.START_CODING_SESSION.name,
                """{"environment":"stratum","project":"enclave"}""",
            ) as StartCodingSessionParams
        assertEquals("stratum", start.environment)
        assertEquals("enclave", start.project)

        val edit =
            ToolArgumentsCodec.decode(
                ToolDefinition.EDIT_FILE.name,
                """{"path":"a.kt","old_text":"x","new_text":"y"}""",
            ) as EditFileParams
        assertEquals("a.kt", edit.path)
        assertEquals("x", edit.old_text)
        assertEquals("y", edit.new_text)

        val read =
            ToolArgumentsCodec.decode(
                ToolDefinition.READ_FILE.name,
                """{"path":"a.kt","start_line":5,"max_lines":20}""",
            ) as ReadFileParams
        assertEquals("a.kt", read.path)
        assertEquals(5, read.start_line)
        assertEquals(20, read.max_lines)
        assertTrue(ToolArgumentsCodec.encode(read).contains("\"start_line\":5"))

        val readDefaultWindow =
            ToolArgumentsCodec.decode(
                ToolDefinition.READ_FILE.name,
                """{"path":"a.kt"}""",
            ) as ReadFileParams
        assertEquals(1, readDefaultWindow.start_line)
        assertNull(readDefaultWindow.max_lines)

        val todos =
            ToolArgumentsCodec.decode(
                ToolDefinition.SET_CODING_TODOS.name,
                """{"todos":["one","two"]}""",
            ) as SetCodingTodosParams
        assertEquals(listOf("one", "two"), todos.todos)

        val log =
            ToolArgumentsCodec.decode(
                ToolDefinition.READ_PROCESS_LOG.name,
                """{"process_id":"p1","lines":50}""",
            ) as ReadProcessLogParams
        assertEquals("p1", log.process_id)
        assertEquals(50, log.lines)
    }

    @Test
    fun `decode empty-params coding tools from an empty object`() {
        assertTrue(ToolArgumentsCodec.decode(ToolDefinition.LIST_PROCESSES.name, "{}") is ListProcessesParams)
        assertTrue(ToolArgumentsCodec.decode(ToolDefinition.CODING_SESSION_STATUS.name, "{}") is CodingSessionStatusParams)
        assertTrue(ToolArgumentsCodec.decode(ToolDefinition.STOP_CODING_SESSION.name, "{}") is StopCodingSessionParams)
    }
}
