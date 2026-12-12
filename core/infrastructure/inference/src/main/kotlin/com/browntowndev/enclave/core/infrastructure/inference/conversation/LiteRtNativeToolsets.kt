package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.domain.model.inference.AppendBlocksParams
import com.browntowndev.enclave.domain.model.inference.ExtractDepth
import com.browntowndev.enclave.domain.model.inference.ExtractFormat
import com.browntowndev.enclave.domain.model.inference.GetMessageContextParams
import com.browntowndev.enclave.domain.model.inference.SearchArtifactParams
import com.browntowndev.enclave.domain.model.inference.StartArtifactParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.domain.model.inference.WebExtractParams
import com.browntowndev.enclave.domain.util.NativeToolResultFormatter
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import com.google.ai.edge.litertlm.tool
import java.util.concurrent.CancellationException as JavaCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json as KJson
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * Native LiteRT [ToolSet] providers for high-frequency and artifact tools.
 *
 * Argument JSON is synthesized with JsonObject builders (ENC-686): field order
 * and defaults mirror the former domain argument-encoding shape exactly.
 * Tools discovered via `tool_discovery_tool` that are not listed here (X APIs, media generation, etc.)
 * remain callable through the envelope [ToolExecutorPort] path when the model uses text/JSON tools.
 */
internal object LiteRtNativeToolsets {
    private const val TAG = "ConversationManagerPort"

    fun buildToolList(
        activeToolNames: List<String>,
        context: LiteRtToolContext,
    ): List<ToolSet> =
        buildList {
            // Sort alphabetically so native toolset order is stable for KV-cache prefix
            // (same rationale as API wire tools[] sort — activation order must not affect placement).
            activeToolNames.sorted().forEach { name ->
                val set: ToolSet? =
                    when (name) {
                        "tool_discovery_tool" -> LocalSearchToolsToolset(context)
                        "web_search" -> LocalSearchToolset(context)
                        "web_extract" -> LocalExtractToolset(context)
                        "attached_image_inspect" -> LocalImageInspectToolset(context)
                        "search_chat_history" -> LocalSearchChatHistoryToolset(context)
                        "search_chat" -> LocalSearchChatToolset(context)
                        "get_message_context" -> LocalGetMessageContextToolset(context)
                        "start_artifact" -> LocalStartArtifactToolset(context)
                        "append_blocks" -> LocalAppendBlocksToolset(context)
                        "search_current_artifact" -> LocalSearchArtifactToolset(context)
                        else -> null
                    }
                if (set != null) add(set)
            }
        }

    /**
     * Production helper: build a list of LiteRT [com.google.ai.edge.litertlm.ToolProvider]
     * instances wrapped via the litertlm `tool(...)` factory. The active-name [buildToolList]
     * overload above is exposed as raw [ToolSet] so unit tests can introspect class identities
     * without depending on litertlm internals.
     */
    fun buildToolProviders(
        activeToolNames: List<String>,
        context: LiteRtToolContext,
    ): List<com.google.ai.edge.litertlm.ToolProvider> = buildToolList(activeToolNames, context).map { tool(it) }

    @Suppress("FunctionNaming")
    internal class LocalSearchToolsToolset(
        private val context: LiteRtToolContext,
    ) : ToolSet {
        @com.google.ai.edge.litertlm.Tool(
            description =
                "Search hidden tool metadata and activate matching executable tools. Use only when the task requires " +
                    "an action unavailable in the active tool set. Never use to look up facts, research a question, " +
                    "or decide whether web_search is needed.",
        )
        fun tool_discovery_tool(
            @ToolParam(
                description =
                    "Executable action to enable, e.g. 'generate an image' or 'search past conversations'. " +
                        "Never a fact, question, topic, or web-search query.",
            )
            capability: String,
            @ToolParam(description = "Maximum number of matches to return.") limit: String? = null,
        ): String =
            runBlocking(Dispatchers.IO) {
                val parsedLimit = limit?.toIntOrNull() ?: ToolSearchThresholds.DEFAULT_SEARCH_LIMIT
                val argumentsJson =
                    buildJsonObject {
                        put("capability", capability)
                        put("limit", parsedLimit.toString())
                    }.toString()
                context.toolLoop.handleToolSearch(
                    argumentsJson = argumentsJson,
                    chatId = context.chatId,
                    turnContext = context,
                )
            }
    }

    @Suppress("FunctionNaming")
    internal class LocalSearchToolset(
        private val context: LiteRtToolContext,
    ) : ToolSet {
        @com.google.ai.edge.litertlm.Tool(
            description =
                "Search the public web for current or explicitly requested online information. " +
                    "Use directly without tool_discovery_tool when a web lookup is needed.",
        )
        fun tavily_web_search(
            @ToolParam(description = "The search query.") query: String,
        ): String =
            dispatchTool(context, ToolDefinition.WEB_SEARCH) {
                ToolCallRequest(
                    toolName = ToolDefinition.WEB_SEARCH.name,
                    argumentsJson = buildJsonObject { put("query", query) }.toString(),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

    @Suppress("FunctionNaming")
    internal class LocalExtractToolset(
        private val context: LiteRtToolContext,
    ) : ToolSet {
        @com.google.ai.edge.litertlm.Tool(description = "Extract and parse the full content from a list of URLs.")
        fun tavily_extract(
            @ToolParam(description = "JSON array of URLs to extract content from.") urls: String,
            @ToolParam(description = "Extraction depth: basic or advanced.") extract_depth: String = "basic",
            @ToolParam(description = "Output format: markdown or text.") format: String = "markdown",
        ): String =
            dispatchTool(context, ToolDefinition.WEB_EXTRACT) {
                val parsedUrls = NativeToolResultFormatter.parseUrls(urls)
                val params =
                    WebExtractParams(
                        urls = parsedUrls,
                        extract_depth =
                            extract_depth.takeIf { it.isNotBlank() }?.let { ExtractDepth.valueOf(it) }
                                ?: ExtractDepth.basic,
                        format = format.takeIf { it.isNotBlank() }?.let { ExtractFormat.valueOf(it) } ?: ExtractFormat.markdown,
                    )
                ToolCallRequest(
                    toolName = ToolDefinition.WEB_EXTRACT.name,
                    argumentsJson = buildJsonObject {
                        putJsonArray("urls") { params.urls.forEach { add(JsonPrimitive(it)) } }
                        put("extract_depth", params.extract_depth.name)
                        put("format", params.format.name)
                    }.toString(),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

    @Suppress("FunctionNaming")
    internal class LocalImageInspectToolset(
        private val context: LiteRtToolContext,
    ) : ToolSet {
        @com.google.ai.edge.litertlm.Tool(description = "Inspect a previously attached image.")
        fun attached_image_inspect(
            @ToolParam(description = "The question about the image.") question: String,
        ): String =
            dispatchTool(context, ToolDefinition.ATTACHED_IMAGE_INSPECT) {
                ToolCallRequest(
                    toolName = ToolDefinition.ATTACHED_IMAGE_INSPECT.name,
                    argumentsJson = buildJsonObject { put("question", question) }.toString(),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

    @Suppress("FunctionNaming")
    internal class LocalSearchChatHistoryToolset(
        private val context: LiteRtToolContext,
    ) : ToolSet {
        @com.google.ai.edge.litertlm.Tool(description = "Search the user's past conversation history for context.")
        fun search_chat_history(
            @ToolParam(description = "The search queries separated by commas.") queries: String,
        ): String =
            dispatchTool(context, ToolDefinition.SEARCH_CHAT_HISTORY) {
                val queryList =
                    queries
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                ToolCallRequest(
                    toolName = ToolDefinition.SEARCH_CHAT_HISTORY.name,
                    argumentsJson =
                        buildJsonObject {
                            putJsonArray("queries") { queryList.forEach { add(JsonPrimitive(it)) } }
                        }.toString(),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

    @Suppress("FunctionNaming")
    internal class LocalSearchChatToolset(
        private val context: LiteRtToolContext,
    ) : ToolSet {
        @com.google.ai.edge.litertlm.Tool(description = "Search messages in a specific chat for details no longer in context.")
        fun search_chat(
            @ToolParam(description = "The ID of the chat to search.") chat_id: String,
            @ToolParam(description = "The search query.") query: String,
        ): String =
            dispatchTool(context, ToolDefinition.SEARCH_CHAT) {
                ToolCallRequest(
                    toolName = ToolDefinition.SEARCH_CHAT.name,
                    argumentsJson =
                        buildJsonObject {
                            put("chat_id", chat_id)
                            put("query", query)
                        }.toString(),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

    @Suppress("FunctionNaming")
    internal class LocalGetMessageContextToolset(
        private val context: LiteRtToolContext,
    ) : ToolSet {
        @com.google.ai.edge.litertlm.Tool(description = "Get messages surrounding a specific message in its chat for more context.")
        fun get_message_context(
            @ToolParam(description = "The ID of the anchor message to get context around.") message_id: String,
            @ToolParam(description = "Number of messages before the anchor message. Default 5.") before: Int = 5,
            @ToolParam(description = "Number of messages after the anchor message. Default 5.") after: Int = 5,
        ): String =
            dispatchTool(context, ToolDefinition.GET_MESSAGE_CONTEXT) {
                val params = GetMessageContextParams(message_id, before, after)
                ToolCallRequest(
                    toolName = ToolDefinition.GET_MESSAGE_CONTEXT.name,
                    argumentsJson = buildJsonObject {
                        put("message_id", params.message_id)
                        put("before", params.before)
                        put("after", params.after)
                    }.toString(),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

    @Suppress("FunctionNaming")
    internal class LocalStartArtifactToolset(
        private val context: LiteRtToolContext,
    ) : ToolSet {
        @com.google.ai.edge.litertlm.Tool(
            description =
                "Start a downloadable PDF or Word (.docx) document. Returns artifact_id for append_blocks. " +
                    "Use when the user asks to make a document, PDF, or Word file. Call once before append_blocks.",
        )
        fun start_artifact(
            @ToolParam(description = "The document title as a top-level string.") title: String,
            @ToolParam(description = "The document author. Leave empty if not specified.") author: String = "",
        ): String =
            dispatchTool(context, ToolDefinition.START_ARTIFACT) {
                val params =
                    StartArtifactParams(
                        title = title,
                        author = author.takeIf { it.isNotBlank() },
                    )
                ToolCallRequest(
                    toolName = ToolDefinition.START_ARTIFACT.name,
                    argumentsJson = buildJsonObject {
                        put("title", params.title)
                        params.author?.let { put("author", it) }
                    }.toString(),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                    assistantMessageId = context.turn.latestAssistantMessageId,
                )
            }
    }

    @Suppress("FunctionNaming")
    internal class LocalAppendBlocksToolset(
        private val context: LiteRtToolContext,
    ) : ToolSet {
        @com.google.ai.edge.litertlm.Tool(
            description =
                "Add sections to the in-progress PDF/Word document. Emit 10-15 blocks per call. " +
                    "Set is_complete=true on the final call to finish export.",
        )
        fun append_blocks(
            @ToolParam(description = "The artifact ID returned by start_artifact.") artifact_id: String,
            @ToolParam(description = "JSON array of document blocks to append.") blocks: String,
            @ToolParam(description = "Set to true when this is the final batch of blocks.") is_complete: Boolean = false,
        ): String =
            dispatchTool(context, ToolDefinition.APPEND_BLOCKS) {
                val blockList =
                    runCatching { KJson.parseToJsonElement(blocks).jsonArray.toList() }
                        .getOrDefault(emptyList())
                val params =
                    AppendBlocksParams(
                        artifactId = artifact_id,
                        blocks = blockList,
                        isComplete = is_complete,
                    )
                ToolCallRequest(
                    toolName = ToolDefinition.APPEND_BLOCKS.name,
                    argumentsJson = buildJsonObject {
                        put("artifactId", params.artifactId)
                        putJsonArray("blocks") { params.blocks.forEach { add(it) } }
                        put("isComplete", params.isComplete)
                    }.toString(),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                    assistantMessageId = context.turn.latestAssistantMessageId,
                )
            }
    }

    @Suppress("FunctionNaming")
    internal class LocalSearchArtifactToolset(
        private val context: LiteRtToolContext,
    ) : ToolSet {
        @com.google.ai.edge.litertlm.Tool(
            description =
                "Search the PDF/Word document currently being written to recall details lost from context.",
        )
        fun search_current_artifact(
            @ToolParam(description = "The artifact ID to search within.") artifact_id: String,
            @ToolParam(description = "The semantic search query.") query: String,
        ): String =
            dispatchTool(context, ToolDefinition.SEARCH_CURRENT_ARTIFACT) {
                val params =
                    SearchArtifactParams(
                        artifactId = artifact_id,
                        query = query,
                    )
                ToolCallRequest(
                    toolName = ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
                    argumentsJson = buildJsonObject {
                        put("artifactId", params.artifactId)
                        put("query", params.query)
                    }.toString(),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                    assistantMessageId = context.turn.latestAssistantMessageId,
                )
            }
    }

    private fun dispatchTool(
        context: LiteRtToolContext,
        toolDefinition: ToolDefinition,
        buildRequest: () -> ToolCallRequest,
    ): String {
        context.toolLoop.loggingPort.debug(TAG, "Executing native tool call: ${toolDefinition.name}")
        context.toolLoop.loggingPort.info(
            TAG,
            "Native tool call requested tool=${toolDefinition.name} modelType=${context.modelType}",
        )
        return try {
            runBlocking(Dispatchers.IO) {
                val req = buildRequest()
                val request = req.copy(modelId = req.modelId ?: context.modelId)
                context.toolLoop.loggingPort.info(
                    TAG,
                    "Dispatching native tool call tool=${request.toolName} provider=${request.provider} modelType=${request.modelType}",
                )
                context.toolLoop.executeToolSafely(request, context)
            }
        } catch (e: JavaCancellationException) {
            throw e
        } catch (t: Throwable) {
            val rootCause = ConversationErrorMapper.rootCause(t)
            context.toolLoop.loggingPort.error(
                TAG,
                "Native tool method failed before safe execution tool=${toolDefinition.name} " +
                    "cause=${rootCause::class.java.simpleName}: ${rootCause.message}",
                rootCause,
            )
            ConversationErrorMapper.executionFailed(toolDefinition.name, rootCause)
        }
    }
}
