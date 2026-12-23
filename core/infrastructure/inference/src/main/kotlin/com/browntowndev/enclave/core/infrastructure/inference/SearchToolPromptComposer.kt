package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolFamily
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.application.port.inference.PromptComposerPort
import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction
import java.util.Locale
import javax.inject.Inject

/** Catalog + active tools threaded through tool-contract rendering (ENC-936 grouping). */
private data class ToolCatalogInputs(
    val toolCatalog: List<ToolCatalogEntry>,
    val activeTools: List<ToolDefinition>,
)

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
                        inputs =
                            ToolCatalogInputs(
                                toolCatalog = toolCatalog,
                                activeTools = activeTools,
                            ),
                        currentChatId = currentChatId,
                        strategy = strategy,
                        includeActiveExamples = !compactStaticPrompt,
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
             * coding family. This forwarding val keeps existing references stable; the text is
             * rendered by [ToolFamilyHintRenderer]. The embedded discovery query is
             * [ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY], shared with the tool-search
             * batteries so the two cannot drift.
             */
            val CODING_TOOLS_HINT_TEXT: String
                get() = ToolFamilyHintRenderer.CODING_HINT_TEXT

            private const val MAX_COMPACT_CORE_MEMORY_ITEMS = 4
            private const val MAX_COMPACT_MEMORY_LINE_CHARS = 120

            private fun formatCoreMemories(
                memories: List<Memory>,
                compact: Boolean,
            ): String {
                if (memories.isEmpty()) return ""

                val identity = memories.filter { it.category == MemoryCategory.CORE_IDENTITY }
                val preferences = memories.filter { it.category == MemoryCategory.PREFERENCES }
                val identityBlock =
                    coreMemorySectionBlock(
                        heading = "## Identity & Background:\n",
                        memories = identity,
                        maxItems =
                            compactCoreMemoryLimit(
                                compact = compact,
                                fullSize = identity.size,
                            ),
                        compact = compact,
                    )
                val preferencesBlock =
                    coreMemorySectionBlock(
                        heading = "## Preferences & Style:\n",
                        memories = preferences,
                        maxItems =
                            remainingCompactCoreMemoryLimit(
                                compact = compact,
                                identitySize = identity.size,
                                preferencesSize = preferences.size,
                            ),
                        compact = compact,
                    )

                return buildString {
                    append("# ABOUT THE USER:\n")
                    append(identityBlock)
                    if (identityBlock.isNotEmpty() && preferencesBlock.isNotEmpty()) append("\n")
                    append(preferencesBlock)
                }.trim()
            }

            private fun compactCoreMemoryLimit(
                compact: Boolean,
                fullSize: Int,
            ): Int = if (compact) MAX_COMPACT_CORE_MEMORY_ITEMS else fullSize

            private fun remainingCompactCoreMemoryLimit(
                compact: Boolean,
                identitySize: Int,
                preferencesSize: Int,
            ): Int =
                if (compact) {
                    (MAX_COMPACT_CORE_MEMORY_ITEMS - identitySize).coerceAtLeast(0)
                } else {
                    preferencesSize
                }

            private fun coreMemorySectionBlock(
                heading: String,
                memories: List<Memory>,
                maxItems: Int,
                compact: Boolean,
            ): String {
                if (memories.isEmpty()) return ""
                return buildString {
                    append(heading)
                    memories
                        .take(maxItems)
                        .forEach { append("- ${formatMemoryLine(it.content, compact)}\n") }
                }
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
                inputs: ToolCatalogInputs,
                currentChatId: String?,
                strategy: ToolCallStrategy,
                includeActiveExamples: Boolean,
                compact: Boolean,
            ): String {
                val toolCatalog = inputs.toolCatalog
                val activeTools = inputs.activeTools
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

                // ENC-975: static family hints (coding/memory/X/media) gated on catalog
                // anchors, compact-surviving. The volatile memory chat-id line is appended
                // explicitly under the memory block on this non-compact catalog path only
                // (its pre-975 position); compact prompts and the SDK-native path never
                // carry the volatile id, and no generic hint renderer sees it.
                val familyHintBlocks =
                    ToolFamilyHintRenderer.blocksForCatalog(toolCatalog = toolCatalog).toMutableList()
                if (!compact && currentChatId != null) {
                    appendMemoryChatIdLine(familyHintBlocks, currentChatId)
                }

                return buildString {
                    append(metadataRules(compact))
                    append("\n\n")
                    append(discoveryBlock)
                    familyHintBlocks.forEach { appendBlock(formatHintBlock(it)) }
                    appendBlock(activeExamplesBlock)
                    appendBlock(strictRules(strategy))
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
                    // ENC-975 family hints; no chat-id line on this path (see catalogToolContract).
                    ToolFamilyHintRenderer.blocksForCatalog(toolCatalog = toolCatalog)
                        .forEach { appendBlock(formatHintBlock(it)) }
                }
            }

            /**
             * Appends the volatile memory chat-id line under the memory family block in
             * [blocks], when that block is present. The only place the chat id enters a
             * family hint; called solely on the non-compact catalog path.
             */
            private fun appendMemoryChatIdLine(
                blocks: MutableList<ToolFamilyHintBlock>,
                currentChatId: String,
            ) {
                val index = blocks.indexOfFirst { it.family == ToolFamily.MEMORY }
                if (index >= 0) {
                    blocks[index] =
                        blocks[index].copy(
                            text =
                                blocks[index].text +
                                    "\nThe current chat ID is \"$currentChatId\". " +
                                    "Use this chat_id with ${ToolDefinition.SEARCH_CHAT.name} after activation.",
                        )
                }
            }

            /** Formats a structured family hint block as its markdown heading line plus text. */
            private fun formatHintBlock(block: ToolFamilyHintBlock): String =
                "# " + block.title.uppercase(Locale.ROOT) + ":\n" + block.text

            /** Appends [block] after the standard blank-line separator when [block] is non-empty. */
            private fun StringBuilder.appendBlock(block: String) {
                if (block.isNotEmpty()) {
                    append("\n\n")
                    append(block)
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
