package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GatewayRequestMapperTest {
    private fun build(
        sessionMessages: List<AgentLoopMessage> =
            listOf(AgentLoopMessage(id = "m1", role = Role.USER, content = "hello")),
        systemPrompt: String = "",
        contextSidecars: String? = null,
        availableTools: List<ToolDefinition> = emptyList(),
        allowToolCall: Boolean = false,
        options: GenerationOptions = GenerationOptions(reasoningBudget = 0),
        credentialId: String? = null,
        provider: ApiProvider? = null,
        openRouterRouting: OpenRouterRoutingConfiguration? = null,
        modelId: String = "model-1",
        resolvedImageParts: Map<String, EnclaveImagePartDto> = emptyMap(),
    ): JsonObject =
        GatewayRequestMapper
            .buildRequest(
                modelId = modelId,
                credentialId = credentialId,
                provider = provider,
                sessionMessages = sessionMessages,
                systemPrompt = systemPrompt,
                contextSidecars = contextSidecars,
                availableTools = availableTools,
                allowToolCall = allowToolCall,
                options = options,
                openRouterRouting = openRouterRouting,
                resolvedImageParts = resolvedImageParts,
            ).toJson()

    private fun messagesOf(body: JsonObject): JsonArray = body["messages"] as JsonArray

    private fun messageAt(
        body: JsonObject,
        index: Int,
    ): JsonObject = messagesOf(body)[index] as JsonObject

    private fun field(
        body: JsonObject,
        key: String,
    ): String? = body[key]?.jsonPrimitive?.contentOrNull

    @Test
    fun `system prompt and sidecars travel as boundary fields, not messages`() {
        val body = build(systemPrompt = "Be helpful", contextSidecars = "sidecar text")

        assertEquals("Be helpful", field(body, "systemPrompt"))
        assertEquals("sidecar text", field(body, "volatileContext"))
        assertEquals(1, messagesOf(body).size)
        assertEquals("user", field(messageAt(body, 0), "role"))
        assertEquals("model-1", field(body, "model"))
        assertEquals("true", field(body, "stream"))
        assertNull(body["credentialId"])
    }

    @Test
    fun `blank system prompt and sidecars are omitted`() {
        val body = build(systemPrompt = " ", contextSidecars = "  ")

        assertNull(body["systemPrompt"])
        assertNull(body["volatileContext"])
        assertEquals(1, messagesOf(body).size)
    }

    @Test
    fun `BYOK credential id is emitted when present`() {
        val body = build(credentialId = "cred-42", provider = ApiProvider.OPENAI)

        assertEquals("cred-42", field(body, "credentialId"))
    }

    @Test
    fun `volatile turn context rides the boundary only for sidecar-delivered providers`() {
        val options =
            GenerationOptions(reasoningBudget = 0, volatileTurnContext = "rag text")
        assertNull(build(options = options, provider = null)["volatileContext"])
        assertNull(build(options = options, provider = ApiProvider.ANTHROPIC)["volatileContext"])
        assertEquals(
            "rag text",
            field(build(options = options, provider = ApiProvider.OPENAI), "volatileContext"),
        )
        assertEquals(
            "rag text\n\nsidecar text",
            field(
                build(options = options, provider = ApiProvider.XAI, contextSidecars = "sidecar text"),
                "volatileContext",
            ),
        )
    }

    @Test
    fun `http and data-uri images become parts on the last user message only`() {
        val options =
            GenerationOptions(
                reasoningBudget = 0,
                imageUris =
                    listOf(
                        "https://example.test/cat.png",
                        "data:image/png;base64,iVBORw0KGgo=",
                        "content://media/external/images/1",
                    ),
            )
        val body =
            build(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "m1", role = Role.USER, content = "first"),
                        AgentLoopMessage(id = "m2", role = Role.USER, content = "second"),
                    ),
                options = options,
                resolvedImageParts =
                    mapOf(
                        "content://media/external/images/1" to
                            EnclaveImagePartDto(data = "U1RBR0VE", mimeType = "image/jpeg"),
                    ),
            )

        assertNull(messageAt(body, 0)["parts"])
        val parts = messageAt(body, 1)["parts"] as JsonArray
        assertEquals(3, parts.size)
        val urlPart = parts[0] as JsonObject
        assertEquals("image", field(urlPart, "type"))
        assertEquals("https://example.test/cat.png", field(urlPart, "url"))
        assertNull(urlPart["data"])
        val dataPart = parts[1] as JsonObject
        assertEquals("image", field(dataPart, "type"))
        assertEquals("iVBORw0KGgo=", field(dataPart, "data"))
        assertEquals("image/png", field(dataPart, "mimeType"))
        assertNull(dataPart["url"])
        val stagedPart = parts[2] as JsonObject
        assertEquals("U1RBR0VE", field(stagedPart, "data"))
        assertEquals("image/jpeg", field(stagedPart, "mimeType"))
    }

    @Test
    fun `unresolved staged image uri fails the mapping instead of dropping silently`() {
        val thrown =
            runCatching {
                build(
                    options =
                        GenerationOptions(
                            reasoningBudget = 0,
                            imageUris = listOf("content://media/external/images/1"),
                        ),
                )
            }.exceptionOrNull()
        assertTrue(
            thrown is com.browntowndev.enclave.domain.model.error.ProvidedInferenceException.Upstream,
            "$thrown",
        )
        assertEquals(
            "gateway_image_unresolved",
            (thrown as com.browntowndev.enclave.domain.model.error.ProvidedInferenceException.Upstream).code,
        )
    }

    @Test
    fun `tool result for a dropped blank-id call is dropped as an orphan`() {
        val metadata =
            "{\"raw_tool_calls\":[{\"name\":\"web_search\",\"arguments_json\":\"{}\"}]}"
        val body =
            build(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "m1", role = Role.USER, content = "hi"),
                        AgentLoopMessage(id = "m2", role = Role.ASSISTANT, content = "", metadataJson = metadata),
                        AgentLoopMessage(
                            id = "m3",
                            role = Role.USER,
                            content = "result",
                            metadataJson = "{\"call_id\":\"call-1\"}",
                        ),
                        AgentLoopMessage(id = "m4", role = Role.USER, content = "next"),
                    ),
            )

        assertEquals(2, messagesOf(body).size)
        assertEquals("user", field(messageAt(body, 0), "role"))
        assertEquals("next", field(messageAt(body, 1), "content"))
    }

    @Test
    fun `tool result paired with an emitted assistant call is kept`() {
        val metadata =
            "{\"raw_tool_calls\":[{\"id\":\"call-1\",\"name\":\"web_search\",\"arguments_json\":\"{}\"}]}"
        val body =
            build(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "m1", role = Role.ASSISTANT, content = "", metadataJson = metadata),
                        AgentLoopMessage(
                            id = "m2",
                            role = Role.USER,
                            content = "result",
                            metadataJson = "{\"call_id\":\"call-1\"}",
                        ),
                    ),
            )

        assertEquals(2, messagesOf(body).size)
        assertEquals("assistant", field(messageAt(body, 0), "role"))
        assertEquals("tool", field(messageAt(body, 1), "role"))
        assertEquals("call-1", field(messageAt(body, 1), "toolCallId"))
    }

    @Test
    fun `tool result rows map to tool role with call id and blank content becomes empty object`() {
        val metadata =
            "{\"raw_tool_calls\":[{\"id\":\"call-1\",\"name\":\"web_search\",\"arguments_json\":\"{}\"}]}"
        val body =
            build(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "m0", role = Role.ASSISTANT, content = "", metadataJson = metadata),
                        AgentLoopMessage(
                            id = "m1",
                            role = Role.USER,
                            content = "",
                            metadataJson = "{\"call_id\":\"call-1\"}",
                        ),
                    ),
            )
        val row = messageAt(body, 1)

        assertEquals("tool", field(row, "role"))
        assertEquals("call-1", field(row, "toolCallId"))
        assertEquals("{}", field(row, "content"))
    }

    @Test
    fun `assistant tool calls drop blank ids and replay thought signature and gated reasoning`() {
        val metadata =
            "{\"raw_tool_calls\":[" +
                "{\"id\":\"c1\",\"name\":\"web_search\",\"arguments_json\":\"{}\",\"thought_signature\":\"sig-1\"}," +
                "{\"name\":\"ignored\",\"arguments_json\":\"{}\"} ]," +
                "\"provider_reasoning\":{\"reasoning_content\":\"because\"}}"
        val messages =
            listOf(
                AgentLoopMessage(id = "m1", role = Role.ASSISTANT, content = "", metadataJson = metadata),
            )

        val withoutReasoning = build(sessionMessages = messages)
        val plainRow = messageAt(withoutReasoning, 0)
        val toolCalls = plainRow["toolCalls"] as JsonArray
        assertEquals(1, toolCalls.size)
        val call = toolCalls[0] as JsonObject
        assertEquals("c1", field(call, "id"))
        assertEquals("web_search", field(call, "name"))
        assertEquals("{}", field(call, "arguments"))
        assertEquals("sig-1", field(call, "thoughtSignature"))
        assertNull(plainRow["reasoningContent"])

        val withReasoning =
            build(
                sessionMessages = messages,
                options = GenerationOptions(reasoningBudget = 0, includeReasoningContentOnRequest = true),
            )
        assertEquals("because", field(messageAt(withReasoning, 0), "reasoningContent"))
        assertEquals("true", field(withReasoning, "includeReasoningContent"))
    }

    @Test
    fun `body-less assistant rows are dropped instead of sending a boundary-invalid empty message`() {
        val body =
            build(
                sessionMessages =
                    listOf(
                        AgentLoopMessage(id = "m1", role = Role.ASSISTANT, content = "   "),
                        AgentLoopMessage(id = "m2", role = Role.USER, content = "hi"),
                    ),
            )

        assertEquals(1, messagesOf(body).size)
        assertEquals("user", field(messageAt(body, 0), "role"))
    }

    @Test
    fun `tools are sorted, gated by allowToolCall, and carry parsed parameters`() {
        val bundle = listOf(ToolDefinition.WEB_SEARCH, ToolDefinition.WEB_EXTRACT)
        val allowed = build(availableTools = bundle, allowToolCall = true)
        val blocked = build(availableTools = bundle, allowToolCall = false)

        assertEquals("auto", field(allowed, "toolChoice"))
        assertNull(blocked["tools"])
        assertNull(blocked["toolChoice"])
        val tools = allowed["tools"] as JsonArray
        assertEquals(
            bundle.map { it.name }.sorted(),
            tools.map { (it as JsonObject)["name"]?.jsonPrimitive?.contentOrNull },
        )
        val first = tools[0] as JsonObject
        assertTrue(first["parameters"] is JsonObject)
        assertTrue((first["parameters"] as JsonObject).isNotEmpty())
    }

    @Test
    fun `sampling fields map with disabled flags and reasoning settings`() {
        val body =
            build(
                options =
                    GenerationOptions(
                        reasoningBudget = 2048,
                        reasoningEffort = ApiReasoningEffort.HIGH,
                        temperature = 0.5f,
                        topP = 0.9f,
                        topK = 40,
                        maxTokens = 1024,
                        chatId = ChatId("chat-9"),
                    ),
            )

        assertEquals(0.5, body["temperature"]?.jsonPrimitive?.doubleOrNull)
        assertEquals(0.9f.toDouble(), body["topP"]?.jsonPrimitive?.doubleOrNull)
        assertEquals("40", field(body, "topK"))
        assertEquals("1024", field(body, "maxTokens"))
        assertEquals("high", field(body, "reasoningEffort"))
        assertEquals("2048", field(body, "reasoningBudget"))
        assertEquals("chat-9", field(body, "threadId"))
        assertNull(body["includeReasoningContent"])
    }

    @Test
    fun `disabled sampling fields and zero reasoning budget are omitted`() {
        val body =
            build(
                options =
                    GenerationOptions(
                        reasoningBudget = 0,
                        temperature = 0.5f,
                        temperatureDisabled = true,
                        topP = 0.9f,
                        topPDisabled = true,
                        topK = 40,
                        topKDisabled = true,
                        maxTokens = 1024,
                        maxTokensDisabled = true,
                    ),
            )

        assertNull(body["temperature"])
        assertNull(body["topP"])
        assertNull(body["topK"])
        assertNull(body["maxTokens"])
        assertNull(body["reasoningBudget"])
        assertNull(body["reasoningEffort"])
    }

    @Test
    fun `zero topK and maxTokens are omitted like a zero reasoning budget`() {
        val body =
            build(
                options =
                    GenerationOptions(
                        reasoningBudget = 0,
                        topK = 0,
                        maxTokens = 0,
                    ),
            )

        assertNull(body["topK"])
        assertNull(body["maxTokens"])
    }

    @Test
    fun `images without a live user message fail instead of dropping silently`() {
        val thrown =
            runCatching {
                build(
                    sessionMessages =
                        listOf(AgentLoopMessage(id = "m1", role = Role.ASSISTANT, content = "hi")),
                    options =
                        GenerationOptions(
                            reasoningBudget = 0,
                            imageUris = listOf("https://example.com/cat.png"),
                        ),
                )
            }.exceptionOrNull()
        assertTrue(
            thrown is com.browntowndev.enclave.domain.model.error.ProvidedInferenceException.Upstream,
            "$thrown",
        )
        assertEquals(
            "gateway_image_unresolved",
            (thrown as com.browntowndev.enclave.domain.model.error.ProvidedInferenceException.Upstream).code,
        )
    }

    @Test
    fun `default routing configuration maps to boundary preferences`() {
        val body = build(openRouterRouting = OpenRouterRoutingConfiguration())
        val routing = body["openRouterRouting"] as JsonObject

        assertEquals("true", field(routing, "allowFallbacks"))
        assertEquals("false", field(routing, "requireParameters"))
        assertEquals("deny", field(routing, "dataCollection"))
        assertEquals("false", field(routing, "zdr"))
        assertEquals("throughput", field(routing, "sort"))
        assertNull(routing["order"])
    }

    @Test
    fun `pinned routing slug maps to order and only with fallbacks off`() {
        val body =
            build(
                openRouterRouting =
                    OpenRouterRoutingConfiguration(
                        preferredProvider = "google-vertex/global_v2.1",
                        allowFallbacks = true,
                        requireParameters = true,
                    ),
            )
        val routing = body["openRouterRouting"] as JsonObject

        assertEquals(listOf("google-vertex/global_v2.1"), (routing["order"] as JsonArray).map { it.jsonPrimitive.content })
        assertEquals(listOf("google-vertex/global_v2.1"), (routing["only"] as JsonArray).map { it.jsonPrimitive.content })
        assertEquals("false", field(routing, "allowFallbacks"))
        assertEquals("true", field(routing, "requireParameters"))
        assertNull(routing["sort"])
    }

    @Test
    fun `invalid routing slug degrades to automatic routing`() {
        val body = build(openRouterRouting = OpenRouterRoutingConfiguration(preferredProvider = "a..b/c"))
        val routing = body["openRouterRouting"] as JsonObject

        assertNull(routing["order"])
        assertEquals("true", field(routing, "allowFallbacks"))
    }

    @Test
    fun `slug sanitization mirrors the server allowlist`() {
        assertEquals("google-vertex/global_v2.1", GatewayRequestMapper.sanitizedSlug("google-vertex/global_v2.1"))
        assertEquals("a".repeat(64), GatewayRequestMapper.sanitizedSlug("a".repeat(64)))
        assertNull(GatewayRequestMapper.sanitizedSlug("a".repeat(65)))
        assertNull(GatewayRequestMapper.sanitizedSlug("a..b/c"))
        assertNull(GatewayRequestMapper.sanitizedSlug("has space/x"))
        assertNull(GatewayRequestMapper.sanitizedSlug(""))
        assertNull(GatewayRequestMapper.sanitizedSlug(null))
    }

    @Test
    fun `image uri mapping accepts http and data uris only`() {
        val url = GatewayRequestMapper.imagePartForUri("https://example.test/a.jpg")
        assertEquals("https://example.test/a.jpg", url?.url)
        assertNull(url?.data)

        val data = GatewayRequestMapper.imagePartForUri("data:image/jpeg;base64,/9j/4AAQ")
        assertEquals("/9j/4AAQ", data?.data)
        assertEquals("image/jpeg", data?.mimeType)

        assertNull(GatewayRequestMapper.imagePartForUri("content://media/external/images/1"))
        assertNull(GatewayRequestMapper.imagePartForUri("/storage/emulated/0/photo.jpg"))
        assertNull(GatewayRequestMapper.imagePartForUri("data:image/png;base64,"))
        assertNull(GatewayRequestMapper.imagePartForUri(""))
    }
}
