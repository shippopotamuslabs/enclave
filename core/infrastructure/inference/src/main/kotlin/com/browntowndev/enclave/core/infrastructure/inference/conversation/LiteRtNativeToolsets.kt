package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.inference.AttachedImageInspectParams
import com.browntowndev.enclave.domain.model.inference.ExtractDepth
import com.browntowndev.enclave.domain.model.inference.ExtractFormat
import com.browntowndev.enclave.domain.model.inference.GetMessageContextParams
import com.browntowndev.enclave.domain.model.inference.SearchChatHistoryParams
import com.browntowndev.enclave.domain.model.inference.SearchChatParams
import com.browntowndev.enclave.domain.model.inference.SearchToolsParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.domain.model.inference.WebExtractParams
import com.browntowndev.enclave.domain.model.inference.WebSearchParams
import com.browntowndev.enclave.domain.util.NativeToolResultFormatter
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import com.google.ai.edge.litertlm.tool
import java.util.concurrent.CancellationException as JavaCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * Native LiteRT [ToolSet] providers for high-frequency tools.
 *
 * Argument JSON is encoded through the [LiteRtToolContext] codec port
 * (ENC-686): the infrastructure codec owns the wire shape.
 * Tools discovered via `tool_discovery_tool` that are not listed here (X APIs, media generation, etc.)
 * remain callable through the envelope [ToolExecutorPort] path when the model uses text/JSON tools.
 */
// ENC-780: sanctioned per the rule's contract record - LiteRT native tool callbacks are synchronous; runBlocking bridges
// the suspend tool loop at these sites only.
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
                        ToolDefinition.SEARCH_TOOLS.name -> LocalSearchToolsToolset(context)
                        ToolDefinition.WEB_SEARCH.name -> LocalSearchToolset(context)
                        ToolDefinition.WEB_EXTRACT.name -> LocalExtractToolset(context)
                        ToolDefinition.ATTACHED_IMAGE_INSPECT.name -> LocalImageInspectToolset(context)
                        ToolDefinition.SEARCH_CHAT_HISTORY.name -> LocalSearchChatHistoryToolset(context)
                        ToolDefinition.SEARCH_CHAT.name -> LocalSearchChatToolset(context)
                        ToolDefinition.GET_MESSAGE_CONTEXT.name -> LocalGetMessageContextToolset(context)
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

    /**
     * Native @Tool method name for a canonical executor name (ENC-1242 replay).
     * Only the tavily tools differ; every other callable name is its own native name.
     * Keep beside the @Tool methods below so the mapping cannot drift from them.
     */
    fun nativeToolName(canonicalName: String): String =
        when (canonicalName) {
            ToolDefinition.WEB_SEARCH.name -> "tavily_web_search"
            ToolDefinition.WEB_EXTRACT.name -> "tavily_extract"
            else -> canonicalName
        }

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
                    context.toolArgumentsCodecPort.encode(
                        SearchToolsParams(capability = capability, limit = parsedLimit),
                    )
                context.toolLoop.handleToolSearch(
                    argumentsJson = argumentsJson,
                    chatId = context.chatId,
                    turnContext = context,
                )
            }
    }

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
                    argumentsJson = context.toolArgumentsCodecPort.encode(WebSearchParams(query)),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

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
                    argumentsJson = context.toolArgumentsCodecPort.encode(params),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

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
                    argumentsJson = context.toolArgumentsCodecPort.encode(AttachedImageInspectParams(question)),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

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
                        context.toolArgumentsCodecPort.encode(SearchChatHistoryParams(queries = queryList)),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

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
                        context.toolArgumentsCodecPort.encode(SearchChatParams(chat_id = chat_id, query = query)),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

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
                    argumentsJson = context.toolArgumentsCodecPort.encode(params),
                    provider = "LITERT",
                    modelType = context.modelType,
                    chatId = context.chatId,
                    userMessageId = context.userMessageId,
                )
            }
    }

    private fun dispatchTool(
        context: LiteRtToolContext,
        toolDefinition: ToolDefinition,
        buildRequest: () -> ToolCallRequest,
    ): String {
        DebugLog.d(TAG, "Executing native tool call: ${toolDefinition.name}")
        DebugLog.i(
            TAG,
            "Native tool call requested tool=${toolDefinition.name} modelType=${context.modelType}",
        )
        return try {
            runBlocking(Dispatchers.IO) {
                val req = buildRequest()
                val request = req.copy(modelId = req.modelId ?: context.modelId)
                DebugLog.i(
                    TAG,
                    "Dispatching native tool call tool=${request.toolName} provider=${request.provider} modelType=${request.modelType}",
                )
                context.toolLoop.executeToolSafely(request, context)
            }
        } catch (e: JavaCancellationException) {
            throw e
        } catch (t: Throwable) {
            val rootCause = ConversationErrorMapper.rootCause(t)
            DebugLog.e(
                TAG,
                "Native tool method failed before safe execution tool=${toolDefinition.name} " +
                    "cause=${rootCause::class.java.simpleName}: ${rootCause.message}",
                rootCause,
            )
            val failure = ConversationErrorMapper.executionFailed(toolDefinition.name, rootCause)
            // ENC-1242: this failure still reaches the runtime as the tool result.
            // When the request build threw, executeToolSafely never recorded the turn;
            // record it here with no arguments, since no request was ever produced.
            // A throw out of executeToolSafely likewise recorded nothing on its way out.
            context.toolLoop.recordCompletedTurn(toolDefinition.name, argumentsJson = "", resultJson = failure)
            failure
        }
    }
}
