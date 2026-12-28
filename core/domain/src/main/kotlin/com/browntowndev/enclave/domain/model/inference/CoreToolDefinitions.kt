package com.browntowndev.enclave.domain.model.inference

internal object CoreToolDefinitions {
    val SEARCH_TOOLS =
        ToolDefinition(
            name = "tool_discovery_tool",
            categories = listOf(ToolCategory.DISCOVERY),
            description =
                "Search hidden tool metadata and activate matching executable tools. Use only when the task requires " +
                    "an action unavailable in the active tool set. Never use to look up facts, research a question, " +
                    "or decide whether web_search is needed.",
            parametersClass = SearchToolsParams::class,
            disclosureMode = ToolDisclosureMode.PRELOADED,
            supportsLazyDisclosure = false,
        )

    @Suppress("MaxLineLength")
    val READ_CONTEXT_REFERENCE =
        ToolDefinition(
            name = "read_context_reference",
            categories = listOf(ToolCategory.CONTEXT),
            description =
                "[RARE] Fetch exact content for a context reference ID only when a spill envelope or context sidecar " +
                    "explicitly names that ID. Never use for discovery, search, or browsing references. " +
                    "IDs starting with tool-schema- return the full deferred tool registry (all tools)—use " +
                    "tool_discovery_tool instead. Route retrieval needs: past conversations → search_chat_history; " +
                    "web/current facts → web_search; hidden executable tools → tool_discovery_tool.",
            parametersClass = ReadContextReferenceParams::class,
            disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
            supportsLazyDisclosure = true,
            resultPolicy =
                ToolResultPolicy(
                    spillStoredCopyOnly = true,
                    skipResultTruncation = true,
                    preserveInMicroCompaction = false,
                ),
        )

    val WEB_SEARCH =
        ToolDefinition(
            name = "web_search",
            categories = listOf(ToolCategory.WEB),
            description =
                "Search the public web for current or explicitly requested online information. " +
                    "Use directly without tool_discovery_tool when a web lookup is needed.",
            parametersClass = WebSearchParams::class,
            displayName = "Searching the web...",
            catalogAliases = listOf("websearch"),
            disclosureMode = ToolDisclosureMode.PRELOADED,
        )

    @Suppress("MaxLineLength")
    val WEB_EXTRACT =
        ToolDefinition(
            name = "web_extract",
            categories = listOf(ToolCategory.WEB),
            description =
                "Extract and parse the full content from a list of URLs. " +
                    "Use this to read the details of webpages returned by web_search.",
            parametersClass = WebExtractParams::class,
            displayName = "Reading webpage content...",
            catalogAliases = listOf("web_fetch"),
            schemaDefaults =
                mapOf(
                    "extract_depth" to ToolDefaultValue.Text("basic"),
                    "format" to ToolDefaultValue.Text("markdown"),
                ),
            argumentRepairs =
                ToolArgumentRepairs(
                    specialValues =
                        listOf(
                            ToolSpecialValueRepair.StripLeadingBracketFromArrayStrings(field = "urls"),
                        ),
                ),
            disclosureMode = ToolDisclosureMode.PRELOADED,
        )

    val ATTACHED_IMAGE_INSPECT =
        ToolDefinition(
            name = "attached_image_inspect",
            categories = listOf(ToolCategory.VISION),
            description = "Inspect an attached image to answer a question about it.",
            parametersClass = AttachedImageInspectParams::class,
            displayName = "Inspecting image...",
            disclosureMode = ToolDisclosureMode.PRELOADED,
        )

    @Suppress("MaxLineLength")
    val SEARCH_CHAT_HISTORY =
        ToolDefinition(
            name = "search_chat_history",
            categories = listOf(ToolCategory.MEMORY),
            description = "Search the user's past conversation history for messages matching queries. Returns matching messages from across all chats, each with its chat_id and chat_name. Use when the user mentions or references something from a past conversation. Provide multiple query variants (synonyms, alternate phrasings, related terms) to cast a wide net. If you find a relevant message and need more context from that chat, use search_chat with the chat_id.",
            parametersClass = SearchChatHistoryParams::class,
            displayName = "Searching chat history...",
            argumentRepairs =
                ToolArgumentRepairs(
                    specialValues =
                        listOf(
                            ToolSpecialValueRepair.ScalarToArray(source = "query", target = "queries"),
                        ),
                ),
        )

    @Suppress("MaxLineLength")
    val SEARCH_CHAT =
        ToolDefinition(
            name = "search_chat",
            categories = listOf(ToolCategory.MEMORY),
            description = "Search messages in a specific chat for details no longer in the context window due to summarization or FIFO eviction. Use when the user references something from earlier in a conversation that you cannot recall. Requires a chat_id (obtained from search_chat_history or from the current chat ID provided in your instructions).",
            parametersClass = SearchChatParams::class,
            displayName = "Searching chat...",
        )

    val GET_MESSAGE_CONTEXT =
        ToolDefinition(
            name = "get_message_context",
            categories = listOf(ToolCategory.MEMORY),
            description =
                "Get messages surrounding a specific message in its chat. " +
                    "Use when you found a relevant message via search but need more surrounding context " +
                    "to understand the conversation. Returns messages before and after the specified message " +
                    "in chronological order.",
            parametersClass = GetMessageContextParams::class,
        )

    @Suppress("MaxLineLength")
    val MANAGE_MEMORIES =
        ToolDefinition(
            name = "manage_memories",
            categories = listOf(ToolCategory.MEMORY),
            description =
                "Manage the user's memories. Use this to save important information " +
                    "about the user (identity, preferences, ideologies, etc.) or project context " +
                    "that you should remember across all conversations. You can also update, " +
                    "delete, or search existing memories.",
            parametersClass = ManageMemoriesParams::class,
            reproducible = false,
        )

    val START_ARTIFACT =
        ToolDefinition(
            name = "start_artifact",
            categories = listOf(ToolCategory.ARTIFACT),
            description =
                "Start creating a downloadable document for the user (exported as PDF or Word .docx). " +
                    "This is the offline fallback document path: use it for a simple PDF or Word document " +
                    "only when no coding tools are available in this conversation — not for casual chat replies. " +
                    "Returns artifact_id for append_blocks. " +
                    "Call once per document before any append_blocks. " +
                    "Required: top-level `title` (string). Optional: `author`. " +
                    "Do not put the title only inside nested metadata; " +
                    "after this succeeds once, use append_blocks only (do not call start_artifact again).",
            parametersClass = StartArtifactParams::class,
            displayName = "Creating document...",
            reproducible = false,
        )

    val APPEND_BLOCKS =
        ToolDefinition(
            name = "append_blocks",
            categories = listOf(ToolCategory.ARTIFACT),
            prerequisites = setOf("start_artifact"),
            description =
                "Add content to the in-progress fallback PDF/Word document started with start_artifact. " +
                    "ONLY include NEW blocks in each call. Do NOT resend previously appended blocks. " +
                    "Use artifactId from start_artifact. " +
                    "Include the final blocks AND set isComplete:true in the same call — " +
                    "do not make a separate empty-blocks finalization call. " +
                    "When isComplete is true, the user can export the finished PDF or Word document.",
            parametersClass = AppendBlocksParams::class,
            displayName = "Writing document...",
            reproducible = false,
            schemaDefaults = mapOf("isComplete" to ToolDefaultValue.Flag(false)),
            argumentRepairs =
                ToolArgumentRepairs(
                    aliases =
                        listOf(
                            ToolParameterAlias(alias = "artifact_id", canonical = "artifactId"),
                            ToolParameterAlias(alias = "is_complete", canonical = "isComplete"),
                            ToolParameterAlias(alias = "complete", canonical = "isComplete"),
                        ),
                    specialValues =
                        listOf(
                            ToolSpecialValueRepair.ValidateStringifiedJsonArray(field = "blocks"),
                        ),
                ),
            resultPolicy =
                ToolResultPolicy(
                    spillStoredCopyOnly = true,
                    skipResultTruncation = true,
                    preserveInMicroCompaction = true,
                ),
            greedyExtensionTurns = 20u,
        )

    val SEARCH_CURRENT_ARTIFACT =
        ToolDefinition(
            name = "search_current_artifact",
            categories = listOf(ToolCategory.ARTIFACT),
            prerequisites = setOf("start_artifact"),
            description =
                "Search within the fallback PDF/Word document currently being written for names, " +
                    "figures, or sections that may have been compressed out of context. " +
                    "Requires artifactId from start_artifact.",
            parametersClass = SearchArtifactParams::class,
            displayName = "Searching document...",
            argumentRepairs =
                ToolArgumentRepairs(
                    aliases = listOf(ToolParameterAlias(alias = "artifact_id", canonical = "artifactId")),
                ),
        )

    /**
     * Pseudo-tool for the legacy single-call document generation path (ENC-701):
     * not in [ALL_TOOLS] (never in chat catalogs), but generation scope must
     * still resolve it. Its [ToolKind.PSEUDO] kind keeps it out of the universe:
     * the reflected declared set below is filtered on kind, never on names.
     */
    val GENERATE_ARTIFACT =
        ToolDefinition(
            name = "generate_artifact",
            description =
                "Generate a downloadable document (PDF or Word) from markdown content in a single call.",
            parametersClass = GenerateArtifactParams::class,
            displayName = "Generating document...",
            kind = ToolKind.PSEUDO,
        )
}
