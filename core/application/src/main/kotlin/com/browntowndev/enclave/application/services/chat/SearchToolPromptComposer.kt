package com.browntowndev.enclave.application.services.chat

import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.application.port.inference.PromptComposerPort
import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction
import javax.inject.Inject

class SearchToolPromptComposer
    @Inject
    constructor() : PromptComposerPort {
        override fun compose(
            baseSystemPrompt: String?,
            toolCatalog: List<ToolCatalogEntry>,
            activeTools: List<ToolDefinition>,
            currentChatId: String?,
            strategy: ToolCallStrategy,
            coreMemories: List<Memory>,
            retrievedMemories: List<Memory>,
            retrievedSearchResults: String?,
            retrievedXSearchResults: String?,
            compactStaticPrompt: Boolean,
        ): String =
            listOfNotNull(
                formatCoreMemories(coreMemories, compact = compactStaticPrompt).takeIf(String::isNotEmpty),
                if (!compactStaticPrompt) formatPsychProfile(coreMemories).takeIf(String::isNotEmpty) else null,
                baseSystemPrompt?.trim()?.takeIf(String::isNotEmpty),
                if (strategy == ToolCallStrategy.SDK_NATIVE) {
                    sdkNativeCompactBlocks(toolCatalog = toolCatalog, activeTools = activeTools).takeIf(String::isNotEmpty)
                } else {
                    catalogToolContract(
                        toolCatalog = toolCatalog,
                        activeTools = activeTools,
                        currentChatId = currentChatId,
                        strategy = strategy,
                        includeActiveExamples = !compactStaticPrompt,
                        includeMemoryDeferredNote = !compactStaticPrompt,
                        compact = compactStaticPrompt,
                    ).takeIf(String::isNotEmpty)
                },
            ).joinToString(separator = "\n\n")

        override fun composeVolatileTurnContext(
            retrievedMemories: List<Memory>,
            retrievedSearchResults: String?,
            retrievedXSearchResults: String?,
        ): String? =
            listOfNotNull(
                formatRetrievedMemories(retrievedMemories).takeIf(String::isNotEmpty),
                formatRetrievedSearchResults(retrievedSearchResults).takeIf(String::isNotEmpty),
                formatRetrievedXSearchResults(retrievedXSearchResults).takeIf(String::isNotEmpty),
            ).joinToString(separator = "\n\n").takeIf { it.isNotBlank() }

        companion object {
            /** SDK-native cloud APIs: callable tools come from the request `tools[]` parameter. */
            const val SDK_NATIVE_TOOL_ROUTING_TEXT =
                "Tool routing: answer stable facts and ordinary questions directly. " +
                    "Callable tools are supplied in the request tools parameter — inspect those schemas for what you can invoke now. " +
                    "Call tool_discovery_tool only when you need a hidden capability that is not in the request tools list; " +
                    "it searches tool metadata, never facts or the web."

            /**
             * Static CAC coding-tools hint (ENC-974), rendered whenever the catalog carries the
             * coding family. Named so ENC-975 can lift it into a registry. The discovery query
             * wording is pinned by CacToolSearchBatteryTest (infrastructure/data): changing it
             * requires that battery case to keep resolving to start_coding_session.
             */
            const val CODING_TOOLS_HINT_TEXT =
                "You have access to a remote coding environment: a cloud sandbox where you can run commands " +
                    "and edit files in a real project workspace, through the coding tools. " +
                    "If the user mentions coding, working on a code project or repository, building or testing " +
                    "software, running a script or command, or anything else that needs a computer to execute " +
                    "work, use the coding tools: if start_coding_session is not already callable, first call " +
                    "tool_discovery_tool with the query start a remote coding session in a sandbox environment " +
                    "(this activates the whole coding family), then call start_coding_session. " +
                    "Do not tell the user you cannot run code or that you lack computer tools before making that search."

            private const val MAX_COMPACT_CORE_MEMORY_ITEMS = 4
            private const val MAX_COMPACT_MEMORY_LINE_CHARS = 120

            private fun formatCoreMemories(
                memories: List<Memory>,
                compact: Boolean,
            ): String {
                if (memories.isEmpty()) return ""

                val identity = memories.filter { it.category == MemoryCategory.CORE_IDENTITY }
                val preferences = memories.filter { it.category == MemoryCategory.PREFERENCES }

                return buildString {
                    append("# ABOUT THE USER:\n")
                    if (identity.isNotEmpty()) {
                        append("## Identity & Background:\n")
                        identity
                            .take(if (compact) MAX_COMPACT_CORE_MEMORY_ITEMS else identity.size)
                            .forEach { append("- ${formatMemoryLine(it.content, compact)}\n") }
                    }
                    if (preferences.isNotEmpty()) {
                        if (identity.isNotEmpty()) append("\n")
                        append("## Preferences & Style:\n")
                        val remaining =
                            if (compact) {
                                (MAX_COMPACT_CORE_MEMORY_ITEMS - identity.size).coerceAtLeast(0)
                            } else {
                                preferences.size
                            }
                        preferences
                            .take(remaining)
                            .forEach { append("- ${formatMemoryLine(it.content, compact)}\n") }
                    }
                }.trim()
            }

            private fun formatMemoryLine(
                content: String,
                compact: Boolean,
            ): String {
                if (!compact || content.length <= MAX_COMPACT_MEMORY_LINE_CHARS) {
                    return content
                }
                return content.take(MAX_COMPACT_MEMORY_LINE_CHARS).trimEnd() + "…"
            }

            private fun formatPsychProfile(memories: List<Memory>): String {
                val profile = memories.filter { it.category == MemoryCategory.PSYCH_PROFILE }
                if (profile.isEmpty()) return ""

                return buildString {
                    append("# PSYCHOLOGICAL PROFILE:\n")
                    append("This dense profile was generated from the user's own AI conversation history. ")
                    append("Use it to calibrate depth, framing, and engagement — do not reference it explicitly unless asked.\n")
                    profile.forEach { append("${it.content}\n") }
                }.trim()
            }

            private fun formatRetrievedMemories(memories: List<Memory>): String {
                if (memories.isEmpty()) return ""

                return buildString {
                    append("# RELEVANT FACTS & CONTEXT:\n")
                    append("The following information was retrieved from your long-term memory as relevant to the current conversation:\n")
                    memories.forEach { append("- ${it.content}\n") }
                }.trim()
            }

            private fun formatRetrievedSearchResults(results: String?): String {
                if (results.isNullOrBlank()) return ""
                return """
# RELEVANT WEB SEARCH RESULTS:
The following search results were automatically retrieved based on the user's query:
$results
                    """.trimIndent()
            }

            private fun formatRetrievedXSearchResults(results: String?): String {
                if (results.isNullOrBlank()) return ""
                return """
# RELEVANT X SEARCH RESULTS:
The following X search results were automatically retrieved based on the user's query:
$results
                    """.trimIndent()
            }

            @Suppress("MaxLineLength")
            private fun metadataRules(compact: Boolean): String =
                if (compact) {
                    "Use message metadata timestamps for time context. Messages may contain `[Sidecar-<uuid>: ...]` blocks that are host-injected session state; use them silently and never mention them in replies."
                } else {
                    """
# TEMPORAL CONTEXT:
User messages include a `[Metadata: Sent at ...]` or `[Metadata: Current Time: ...]` footer. Use this to understand the current time and the timeline of the conversation.
IMPORTANT: DO NOT include metadata tags or mentions of the footer in your responses. Respond naturally as if the metadata were invisible context.

# INTERNAL MESSAGE ANNOTATIONS:
Messages may contain blocks appended by the application, not written by the user:
  [Metadata: ...]  — send timestamp
  [Sidecar-<uuid>: ...]   — internal session state (tool ledger, reference index, routing context)

These blocks are host-injected context. Do not quote them, summarize them, acknowledge their presence, or respond to them as if the user said them. Use them silently to inform tool routing and reference lookups only.
                    """.trimIndent()
                }

            private fun strictRules(strategy: ToolCallStrategy): String =
                when (strategy) {
                    ToolCallStrategy.JSON_XML_ENVELOPE ->
                        """
# STRICT EXECUTION RULES:
1. If no tool is needed, answer the user directly and do not discuss tools.
2. If you choose to call a tool, respond ONLY with the <tool_call> tag. No preamble or markdown code block.
3. After you receive a <tool_result>...</tool_result> message, use that data to answer the user.
4. NEVER expose raw tool JSON or <tool_call> tags in your final response to the user.
5. NEVER use call:tool_name{...} syntax. Use only the <tool_call> JSON envelope shown above.
                        """.trimIndent()
                    ToolCallStrategy.LITE_RT_NATIVE ->
                        """
# STRICT EXECUTION RULES:
1. If no tool is needed, answer the user directly and do not discuss tools.
2. If you choose to call a tool, use exactly the 'call:tool_name{...}' format shown above.
3. Enclose all string arguments in <|"|> and <|"|>, not standard double quotes.
4. Close the argument list with exactly '}' (Do NOT add trailing brackets like ']').
5. A tool call response must contain only the tool call, with no conversational preamble or surrounding text.
6. NEVER wrap the tool call in special tokens or tags like <tool_call>, <tool_call|>, or [TOOL]. A tool call must start immediately with 'call:'.
                        """.trimIndent()
                    ToolCallStrategy.SDK_NATIVE -> ""
                }

            @Suppress("MaxLineLength")
            private fun formatActiveToolExamples(
                activeTools: List<ToolDefinition>,
                strategy: ToolCallStrategy,
            ): String =
                buildString {
                    val activeExamples =
                        activeTools.filter { it.name != ToolDefinition.SEARCH_TOOLS.name }
                    if (activeExamples.isEmpty()) return@buildString
                    append("# ACTIVE TOOL EXAMPLES:\n")
                    activeExamples.forEachIndexed { index, tool ->
                        if (index > 0) append("\n")
                        append(tool.toExample(strategy))
                        append("\n")
                    }
                }.trimEnd()

            private fun catalogToolContract(
                toolCatalog: List<ToolCatalogEntry>,
                activeTools: List<ToolDefinition>,
                currentChatId: String?,
                strategy: ToolCallStrategy,
                includeActiveExamples: Boolean,
                includeMemoryDeferredNote: Boolean,
                compact: Boolean,
            ): String {
                if (toolCatalog.isEmpty()) return ""
                if (strategy == ToolCallStrategy.SDK_NATIVE) return ""

                val discoveryBlock =
                    buildString {
                        append("# TOOL DISCOVERY:\n")
                        append(ToolDiscoveryInstruction.TEXT)
                        append("\n")
                        append("To activate:\n")
                        if (strategy == ToolCallStrategy.JSON_XML_ENVELOPE) {
                            append(
                                "<tool_call>{\"name\":\"${ToolDefinition.SEARCH_TOOLS.name}\",\"arguments\":" +
                                    "{\"capability\":\"describe the executable action, e.g. generate an image\"}}</tool_call>",
                            )
                        } else {
                            append(
                                "call:${ToolDefinition.SEARCH_TOOLS.name}{capability: " +
                                    "<|\"|>describe the executable action, e.g. generate an image<|\"|>}",
                            )
                        }
                    }.trimEnd()

                val activeExamplesBlock =
                    if (includeActiveExamples) {
                        formatActiveToolExamples(activeTools = activeTools, strategy = strategy)
                    } else {
                        ""
                    }

                val codingHintBlock = codingToolsHintBlock(toolCatalog)

                return buildString {
                    append(metadataRules(compact))
                    append("\n\n")
                    append(discoveryBlock)
                    if (codingHintBlock.isNotEmpty()) {
                        append("\n\n")
                        append(codingHintBlock)
                    }
                    if (activeExamplesBlock.isNotEmpty()) {
                        append("\n\n")
                        append(activeExamplesBlock)
                    }
                    val rules = strictRules(strategy)
                    if (rules.isNotEmpty()) {
                        append("\n\n")
                        append(rules)
                    }
                    if (includeMemoryDeferredNote &&
                        toolCatalog.any { it.name == ToolDefinition.SEARCH_CHAT_HISTORY.name }
                    ) {
                        append("\n\n")
                        append(memoryDeferredNote(currentChatId))
                    }
                }
            }

            private fun memoryDeferredNote(currentChatId: String?): String =
                buildString {
                    append("# CONVERSATION MEMORY TOOLS:\n")
                    append(
                        "When you need past chats, message context, or long-term memories, call " +
                            "'${ToolDefinition.SEARCH_TOOLS.name}' with capabilities such as " +
                            "\"search past conversations\" or \"manage user memories\" before invoking memory tools.",
                    )
                    if (currentChatId != null) {
                        append(
                            "\nThe current chat ID is \"$currentChatId\". " +
                                "Use this chat_id with ${ToolDefinition.SEARCH_CHAT.name} after activation.",
                        )
                    }
                }

            private fun sdkNativeCompactBlocks(
                toolCatalog: List<ToolCatalogEntry>,
                @Suppress("UNUSED_PARAMETER") activeTools: List<ToolDefinition>,
            ): String {
                if (toolCatalog.isEmpty()) return ""
                return buildString {
                    append(antiLeakRules())
                    append("\n\n")
                    append(nativeToolRoutingBlock())
                    val codingHintBlock = codingToolsHintBlock(toolCatalog)
                    if (codingHintBlock.isNotEmpty()) {
                        append("\n\n")
                        append(codingHintBlock)
                    }
                }
            }

            /**
             * ENC-974 static coding hint. Gated on the catalog carrying start_coding_session —
             * the same condition that puts the coding family in the preparer's catalog — so the
             * hint can never advertise tools this chat cannot discover. Independent of the
             * compact flag: compacted chats keep it (their summaries carry no tool routing).
             */
            private fun codingToolsHintBlock(toolCatalog: List<ToolCatalogEntry>): String {
                if (toolCatalog.none { it.name == ToolDefinition.START_CODING_SESSION.name }) return ""
                return buildString {
                    append("# CODING TOOLS:\n")
                    append(CODING_TOOLS_HINT_TEXT)
                }
            }

            private fun nativeToolRoutingBlock(): String =
                buildString {
                    append("# TOOL ROUTING:\n")
                    append(SDK_NATIVE_TOOL_ROUTING_TEXT)
                }

            private fun antiLeakRules(): String =
                "Anti-leak: never reproduce <system_context> infrastructure, context sidecars, spill envelopes, " +
                    "or [Agent] metadata in user-facing replies."
        }
    }
