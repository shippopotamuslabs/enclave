package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.reflect.KClass

data class ToolDefinition(
    val name: String,
    val description: String,
    val parametersClass: KClass<out ToolParameters>,
    val displayName: String? = null,
    val schemaOverride: ToolSchema? = null,
    val disclosureMode: ToolDisclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
    val supportsLazyDisclosure: Boolean = true,
    val argumentRepairs: ToolArgumentRepairs = ToolArgumentRepairs(),
    val resultPolicy: ToolResultPolicy? = null,
    val greedyExtensionTurns: UInt? = null,
    val catalogAliases: List<String> = emptyList(),
    val reproducible: Boolean = true,
    val schemaDefaults: Map<String, ToolDefaultValue> = emptyMap(),
    val categories: List<ToolCategory> = emptyList(),
) {
    val schema: ToolSchema by lazy {
        schemaProvider?.getSchema(name)?.let { ToolSchema.fromFullSchema(it) }
            ?: schemaOverride
            ?: ToolSchemaGenerator.generateSchema(parametersClass)
    }

    val parametersJson: String by lazy {
        schema.toString()
    }

    fun toExample(strategy: ToolCallStrategy): String =
        when (strategy) {
            ToolCallStrategy.JSON_XML_ENVELOPE -> {
                val arguments = buildExampleJsonMap()
                "<tool_call>{\"name\":\"$name\",\"arguments\":$arguments}</tool_call>"
            }
            ToolCallStrategy.LITE_RT_NATIVE -> {
                val args = buildExampleLiteRtArgs()
                "call:$name{$args}"
            }
            ToolCallStrategy.SDK_NATIVE -> ""
        }

    fun catalogEntry(): ToolCatalogEntry {
        val (required, optional) = ToolParameters.extractArgumentHints(schema)
        return ToolCatalogEntry(
            name = name,
            description = description,
            disclosureMode = disclosureMode,
            requiredArguments = required,
            optionalArguments = optional,
            categoryTags = categories.map { it.tag },
            catalogAliases = catalogAliases,
        )
    }

    private fun buildExampleJsonMap(): String {
        val properties = schema.properties
        val json =
            buildJsonObject {
                properties.forEach { (key, value) ->
                    val jsonObject = value as JsonObject
                    val type = jsonObject.resolveSchemaPropertyType() ?: "string"
                    val enumValue = jsonObject.firstEnumValue()

                    if (enumValue != null) {
                        put(key, enumValue)
                    } else {
                        when (type) {
                            "string" -> put(key, "...")
                            "integer", "number" -> put(key, 0)
                            "boolean" -> put(key, false)
                            "array" -> {
                                val itemsObj = jsonObject["items"]?.jsonObject
                                val exampleElement: JsonElement =
                                    when {
                                        itemsObj?.firstEnumValue() != null -> {
                                            requireNotNull(itemsObj?.firstEnumValue()) {
                                                "Array items enum value was checked non-null above"
                                            }
                                        }
                                        itemsObj?.containsKey("oneOf") == true ||
                                            itemsObj?.containsKey("anyOf") == true ||
                                            itemsObj?.resolveSchemaPropertyType() == "object" -> {
                                            buildJsonObject {
                                                put("type", "paragraph")
                                                put("text", "...")
                                            }
                                        }
                                        else -> {
                                            val itemType = itemsObj?.resolveSchemaPropertyType() ?: "string"
                                            when (itemType) {
                                                "string" -> JsonPrimitive("...")
                                                "integer", "number" -> JsonPrimitive(0)
                                                "boolean" -> JsonPrimitive(false)
                                                else -> JsonPrimitive("...")
                                            }
                                        }
                                    }
                                putJsonArray(key) {
                                    add(exampleElement)
                                }
                            }
                            else -> putJsonObject(key) {}
                        }
                    }
                }
            }
        return json.toString()
    }

    private fun buildExampleLiteRtArgs(): String {
        val properties = schema.properties
        return properties.entries.joinToString(", ") { (key, value) ->
            val jsonObject = value as JsonObject
            val type = jsonObject.resolveSchemaPropertyType() ?: "string"
            val enumValue = jsonObject.firstEnumValue()

            val exampleVal =
                if (enumValue != null) {
                    "<|\"|>${enumValue.exampleLiteral()}<|\"|>"
                } else {
                    when (type) {
                        "string" -> "<|\"|>...<|\"|>"
                        "integer", "number" -> "0"
                        "boolean" -> "false"
                        "array" -> {
                            val itemsObj = jsonObject["items"]?.jsonObject
                            val inner =
                                when {
                                    itemsObj?.firstEnumValue() != null -> {
                                        requireNotNull(itemsObj?.firstEnumValue()) {
                                            "Array items enum value was checked non-null above"
                                        }.exampleLiteral()
                                    }
                                    itemsObj?.containsKey("oneOf") == true ||
                                        itemsObj?.containsKey("anyOf") == true ||
                                        itemsObj?.resolveSchemaPropertyType() == "object" -> {
                                        """[{"type":"paragraph","text":"..."}]"""
                                    }
                                    else -> "..."
                                }
                            "<|\"|>$inner<|\"|>"
                        }
                        else -> "<|\"|>...<|\"|>"
                    }
                }
            "$key: $exampleVal"
        }
    }

    companion object {
        var schemaProvider: DynamicToolSchemaProvider? = null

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

        val START_ARTIFACT =
            ToolDefinition(
                name = "start_artifact",
                categories = listOf(ToolCategory.ARTIFACT),
                description =
                    "Start creating a downloadable document for the user (exported as PDF or Word .docx). " +
                        "Use when they ask to make or write a document, report, plan, PDF, or Word file — " +
                        "not for casual chat replies. Returns artifact_id for append_blocks. " +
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
                description =
                    "Add content to the in-progress PDF/Word document started with start_artifact. " +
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
                description =
                    "Search within the PDF/Word document currently being written for names, " +
                        "figures, or sections that may have been compressed out of context. " +
                        "Requires artifactId from start_artifact.",
                parametersClass = SearchArtifactParams::class,
                displayName = "Searching document...",
                argumentRepairs =
                    ToolArgumentRepairs(
                        aliases = listOf(ToolParameterAlias(alias = "artifact_id", canonical = "artifactId")),
                    ),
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

        @Suppress("MaxLineLength")
        val X_SEARCH =
            ToolDefinition(
                name = "search_x_recent",
                categories = listOf(ToolCategory.X),
                description = "Search for recent posts on X (Twitter). Returns a ranked list of high-impact posts matching the query. Use this to find trending topics, recent events, or public sentiment on X. Results include post text, author information, engagement metrics (impact_score), and media metadata where available. Pruned to surface the most relevant and high-engagement content.",
                parametersClass = XSearchParams::class,
                displayName = "Searching X...",
                catalogAliases = listOf("x_search"),
                schemaDefaults =
                    mapOf(
                        "keywords" to ToolDefaultValue.EmptyList,
                        "any_keywords" to ToolDefaultValue.EmptyList,
                        "exclude_keywords" to ToolDefaultValue.EmptyList,
                        "phrases" to ToolDefaultValue.EmptyList,
                        "hashtags" to ToolDefaultValue.EmptyList,
                        "mentions" to ToolDefaultValue.EmptyList,
                        "query" to ToolDefaultValue.Text(""),
                        "has_geo" to ToolDefaultValue.Flag(false),
                        "has_media" to ToolDefaultValue.Flag(false),
                        "has_images" to ToolDefaultValue.Flag(false),
                        "has_videos" to ToolDefaultValue.Flag(false),
                        "has_links" to ToolDefaultValue.Flag(false),
                        "language" to ToolDefaultValue.Text("en"),
                        "sort_order" to ToolDefaultValue.Text("relevancy"),
                    ),
            )

        val GENERATE_IMAGE =
            ToolDefinition(
                name = "generate_image",
                categories = listOf(ToolCategory.MEDIA),
                description = "Generate an image from a text description.",
                parametersClass = GenerateImageToolParams::class,
                displayName = "Generating Image...",
                reproducible = false,
            )

        val GENERATE_VIDEO =
            ToolDefinition(
                name = "generate_video",
                categories = listOf(ToolCategory.MEDIA),
                description = "Generate a video from a text description.",
                parametersClass = GenerateVideoToolParams::class,
                displayName = "Generating Video...",
                reproducible = false,
            )

        val GENERATE_MUSIC =
            ToolDefinition(
                name = "generate_music",
                categories = listOf(ToolCategory.MEDIA),
                description = "Generate music from a text description.",
                parametersClass = GenerateMusicToolParams::class,
                displayName = "Generating Music...",
                reproducible = false,
            )

        val X_GET_THREAD =
            ToolDefinition(
                name = "x_get_thread",
                categories = listOf(ToolCategory.X),
                description =
                    "Fetch a tweet by URL or ID. Returns requested_post (the exact post from the link) and " +
                        "ancestor_posts (the full chain of posts it replies to, oldest first). " +
                        "data contains both in chronological order. anchor_tweet_id marks the linked post.",
                parametersClass = XGetThreadParams::class,
                displayName = "Reading X Thread...",
                disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
            )

        val X_TRENDING =
            ToolDefinition(
                name = "x_trending",
                categories = listOf(ToolCategory.X),
                description = "Get trending topics for a specific location.",
                parametersClass = XTrendingParams::class,
                displayName = "Checking X Trends...",
                disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
            )

        val X_USER_TWEETS =
            ToolDefinition(
                name = "x_user_tweets",
                categories = listOf(ToolCategory.X),
                description =
                    "Retrieve a user's posts in reverse-chronological order (newest first). " +
                        "Use max_results for page size (5–100, default 10). For page 2+, pass both " +
                        "next_token and pagination_source from the prior response (timeline or search). " +
                        "A null next_token means no further pages. search_text filters by keyword (search API).",
                parametersClass = XUserTweetsParams::class,
                displayName = "Searching X User's Tweets...",
                // ENC-975: pins the hint's "list a user's recent tweets" activation term
                // to this tool over search_x_recent at shipped BM25 thresholds.
                catalogAliases = listOf("list_user_tweets"),
                disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
            )

        val X_MENTION_SEARCH =
            ToolDefinition(
                name = "x_mention_search",
                categories = listOf(ToolCategory.X),
                description = "Search mentions of a specific user.",
                parametersClass = XMentionSearchParams::class,
                displayName = "Searching X Mentions...",
                disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
            )

        val START_CODING_SESSION =
            ToolDefinition(
                name = "start_coding_session",
                categories = listOf(ToolCategory.CODING),
                description =
                    "Start a remote coding session in a sandbox environment on the user's configured coding daemon, " +
                        "the Enclave cloud coding environment. Use this first when the task needs to test something, " +
                        "run commands, or edit files in a remote workspace or repository project. " +
                        "The session is managed by the host for this chat; never supply a session id. " +
                        "Optional environment and project select the sandbox; omit them to use the user's configured defaults.",
                parametersClass = StartCodingSessionParams::class,
                displayName = "Starting coding session...",
                catalogAliases =
                    listOf(
                        "cloud_coding_environment",
                        "remote_coding_session",
                        "enclave_environment",
                        "sandbox_session",
                    ),
                argumentRepairs =
                    ToolArgumentRepairs(
                        aliases =
                            listOf(
                                ToolParameterAlias(alias = "env", canonical = "environment"),
                                ToolParameterAlias(alias = "repo", canonical = "project"),
                            ),
                    ),
            )

        val LIST_CODING_ENVIRONMENTS =
            ToolDefinition(
                name = "list_coding_environments",
                categories = listOf(ToolCategory.CODING),
                description =
                    "List the available coding environments on the user's configured coding daemon, with each " +
                        "environment's published status and version, plus the configured default environment and " +
                        "default project. Use to answer which coding environments or projects are available, and " +
                        "where a coding session would run, before starting one. A project may be an owner/repo " +
                        "slug passed directly to start_coding_session. Read-only: works before any coding " +
                        "session exists; no session is required or created.",
                parametersClass = ListCodingEnvironmentsParams::class,
                displayName = "Listing coding environments...",
                catalogAliases =
                    listOf(
                        "list_coding_projects",
                        "available_coding_environments",
                        "which_coding_environments",
                    ),
            )

        val RUN_COMMAND =
            ToolDefinition(
                name = "run_command",
                categories = listOf(ToolCategory.CODING),
                description =
                    "Run a shell command in the sandbox workspace of the remote coding session and return stdout, " +
                        "stderr, and the exit code. Use for a build, to test code, run a script, or run a terminal " +
                        "command in the remote repository workspace on the coding daemon: build the project, run " +
                        "the test suite. Requires an active coding session: call start_coding_session first. " +
                        "Set background=true for long-running commands to detach them and receive a process_id " +
                        "for list_processes, read_process_log, and kill_process.",
                parametersClass = RunCommandParams::class,
                displayName = "Running command...",
                catalogAliases =
                    listOf(
                        "shell_command",
                        "terminal_command",
                        "run_shell_command",
                        "sandbox_shell",
                    ),
                argumentRepairs =
                    ToolArgumentRepairs(
                        aliases =
                            listOf(
                                ToolParameterAlias(alias = "timeout", canonical = "timeout_ms"),
                                ToolParameterAlias(alias = "timeoutMs", canonical = "timeout_ms"),
                            ),
                    ),
                resultPolicy = ToolResultPolicy(spillStoredCopyOnly = true),
            )

        val READ_FILE =
            ToolDefinition(
                name = "read_file",
                categories = listOf(ToolCategory.CODING),
                description =
                    "Read a text (code) file from the remote coding session workspace by relative path. " +
                        "Open source files in the remote repository project to inspect code before editing it. " +
                        "Requires an active coding session (start_coding_session first).",
                parametersClass = ReadFileParams::class,
                displayName = "Reading file...",
                catalogAliases =
                    listOf(
                        "read_workspace_file",
                        "open_source_file",
                        "inspect_file",
                    ),
                argumentRepairs =
                    ToolArgumentRepairs(
                        aliases =
                            listOf(
                                ToolParameterAlias(alias = "file_path", canonical = "path"),
                                ToolParameterAlias(alias = "startLine", canonical = "start_line"),
                                ToolParameterAlias(alias = "maxLines", canonical = "max_lines"),
                            ),
                    ),
                resultPolicy = ToolResultPolicy(spillStoredCopyOnly = true),
            )

        val WRITE_FILE =
            ToolDefinition(
                name = "write_file",
                categories = listOf(ToolCategory.CODING),
                description =
                    "Write a text file in the remote coding session workspace, creating it or replacing its contents. " +
                        "Create new source (code) files in the remote repository project workspace. " +
                        "The path is relative to the workspace. Requires an active coding session.",
                parametersClass = WriteFileParams::class,
                displayName = "Writing file...",
                catalogAliases =
                    listOf(
                        "create_workspace_file",
                        "write_source_file",
                        "create_file",
                    ),
                argumentRepairs =
                    ToolArgumentRepairs(
                        aliases = listOf(ToolParameterAlias(alias = "file_path", canonical = "path")),
                    ),
            )

        val EDIT_FILE =
            ToolDefinition(
                name = "edit_file",
                categories = listOf(ToolCategory.CODING),
                description =
                    "Replace old_text with new_text in a file in the remote coding session workspace. " +
                        "Edit or modify a source file in the remote repository project; " +
                        "old_text must match the file contents exactly. Requires an active coding session.",
                parametersClass = EditFileParams::class,
                displayName = "Editing file...",
                catalogAliases =
                    listOf(
                        "edit_source_file",
                        "replace_file_text",
                        "modify_file",
                    ),
                argumentRepairs =
                    ToolArgumentRepairs(
                        aliases =
                            listOf(
                                ToolParameterAlias(alias = "file_path", canonical = "path"),
                                ToolParameterAlias(alias = "oldText", canonical = "old_text"),
                                ToolParameterAlias(alias = "newText", canonical = "new_text"),
                            ),
                    ),
            )

        val LIST_PROCESSES =
            ToolDefinition(
                name = "list_processes",
                categories = listOf(ToolCategory.CODING),
                description =
                    "List the background processes (jobs) running in the coding session sandbox workspace, " +
                        "with process ids and status. Use to see running builds, tests, and shell jobs in the " +
                        "remote workspace. Requires an active coding session.",
                parametersClass = ListProcessesParams::class,
                displayName = "Listing processes...",
                catalogAliases =
                    listOf(
                        "list_background_processes",
                        "show_running_processes",
                        "background_processes",
                    ),
            )

        val READ_PROCESS_LOG =
            ToolDefinition(
                name = "read_process_log",
                categories = listOf(ToolCategory.CODING),
                description =
                    "Read the captured output log of a background process in the coding session by process_id. " +
                        "Use for build output, test logs, and shell output from the remote workspace sandbox. " +
                        "Requires an active coding session.",
                parametersClass = ReadProcessLogParams::class,
                displayName = "Reading process log...",
                catalogAliases =
                    listOf(
                        "read_background_log",
                        "process_output_log",
                        "background_process_output",
                    ),
                argumentRepairs =
                    ToolArgumentRepairs(
                        aliases = listOf(ToolParameterAlias(alias = "processId", canonical = "process_id")),
                    ),
                resultPolicy = ToolResultPolicy(spillStoredCopyOnly = true),
            )

        val KILL_PROCESS =
            ToolDefinition(
                name = "kill_process",
                categories = listOf(ToolCategory.CODING),
                description =
                    "Terminate a background process in the coding session by process_id: stop or kill a running " +
                        "shell job, build, or test process in the remote sandbox workspace. " +
                        "Requires an active coding session.",
                parametersClass = KillProcessParams::class,
                displayName = "Stopping process...",
                catalogAliases =
                    listOf(
                        "stop_background_process",
                        "terminate_process",
                        "kill_background_process",
                    ),
                argumentRepairs =
                    ToolArgumentRepairs(
                        aliases = listOf(ToolParameterAlias(alias = "processId", canonical = "process_id")),
                    ),
            )

        val CODING_SESSION_STATUS =
            ToolDefinition(
                name = "coding_session_status",
                categories = listOf(ToolCategory.CODING),
                description =
                    "Check on the current remote coding session status for this chat: provisioning, running, waiting, " +
                        "done, failed, or stopped, plus environment, project, workdir, and todos. " +
                        "Use list_processes to inspect background processes. " +
                        "Use to get the session state or recover it after context loss. Returns no active session " +
                        "when none has been started for this chat.",
                parametersClass = CodingSessionStatusParams::class,
                displayName = "Checking coding session...",
                catalogAliases =
                    listOf(
                        "remote_session_status",
                        "check_coding_session",
                        "session_status_check",
                    ),
            )

        val SET_CODING_TODOS =
            ToolDefinition(
                name = "set_coding_todos",
                categories = listOf(ToolCategory.CODING),
                description =
                    "Set the todo list for the coding session: the session task list and plan. Provide the full " +
                        "replacement list of task strings in order. Requires an active coding session in the " +
                        "remote workspace.",
                parametersClass = SetCodingTodosParams::class,
                displayName = "Updating todos...",
                catalogAliases =
                    listOf(
                        "coding_todos",
                        "set_task_list",
                        "session_todo_list",
                    ),
            )

        val STOP_CODING_SESSION =
            ToolDefinition(
                name = "stop_coding_session",
                categories = listOf(ToolCategory.CODING),
                description =
                    "Stop (end) the remote coding session for this chat and tear down its sandbox. " +
                        "Use when the coding task is finished. The chat can start a fresh session afterwards " +
                        "in the remote workspace.",
                parametersClass = StopCodingSessionParams::class,
                displayName = "Stopping coding session...",
                catalogAliases =
                    listOf(
                        "stop_remote_session",
                        "end_coding_session",
                        "teardown_sandbox",
                    ),
            )

        /** The twelve CAC coding tools, in family order (ENC-971 single source). */
        val CODING_TOOLS =
            listOf(
                START_CODING_SESSION,
                LIST_CODING_ENVIRONMENTS,
                RUN_COMMAND,
                READ_FILE,
                WRITE_FILE,
                EDIT_FILE,
                LIST_PROCESSES,
                READ_PROCESS_LOG,
                KILL_PROCESS,
                CODING_SESSION_STATUS,
                SET_CODING_TODOS,
                STOP_CODING_SESSION,
            )

        /** Names of [CODING_TOOLS], in family order. */
        val CODING_TOOL_NAMES: List<String> = CODING_TOOLS.map { it.name }

        /** [CODING_TOOL_NAMES] as a set — the single source for coding-family membership checks. */
        val CODING_TOOL_NAME_SET: Set<String> = CODING_TOOL_NAMES.toSet()

        /**
         * The gate-handled coding pair: start/stop are handled by the inference
         * host gate (ENC-392/395), not by the coding tool executor.
         */
        val GATE_HANDLED_CODING_TOOLS: List<ToolDefinition> = listOf(START_CODING_SESSION, STOP_CODING_SESSION)

        /**
         * Coding tools routed to the coding tool executor (the whole family
         * except the gate-handled pair in [GATE_HANDLED_CODING_TOOLS]). The
         * single source for executor routing (ENC-985).
         */
        val EXECUTOR_BACKED_CODING_TOOLS: List<ToolDefinition> =
            CODING_TOOLS.filter { it !in GATE_HANDLED_CODING_TOOLS }

        /** Names of [EXECUTOR_BACKED_CODING_TOOLS], in family order. */
        val EXECUTOR_BACKED_CODING_TOOL_NAMES: List<String> = EXECUTOR_BACKED_CODING_TOOLS.map { it.name }

        /** [EXECUTOR_BACKED_CODING_TOOL_NAMES] as a set, for executor routing membership checks. */
        val EXECUTOR_BACKED_CODING_TOOL_NAME_SET: Set<String> = EXECUTOR_BACKED_CODING_TOOL_NAMES.toSet()

        /** Web tools (ENC-985 single source for network/taint groupings). */
        val WEB_TOOLS: List<ToolDefinition> = listOf(WEB_SEARCH, WEB_EXTRACT)

        /** Names of [WEB_TOOLS]. */
        val WEB_TOOL_NAMES: List<String> = WEB_TOOLS.map { it.name }

        /** [WEB_TOOL_NAMES] as a set. */
        val WEB_TOOL_NAME_SET: Set<String> = WEB_TOOL_NAMES.toSet()

        /** X tools: search plus the four companions (ENC-985 single source for network/taint groupings). */
        val X_TOOLS: List<ToolDefinition> = listOf(X_SEARCH, X_GET_THREAD, X_TRENDING, X_USER_TWEETS, X_MENTION_SEARCH)

        /** Names of [X_TOOLS]. */
        val X_TOOL_NAMES: List<String> = X_TOOLS.map { it.name }

        /** [X_TOOL_NAMES] as a set. */
        val X_TOOL_NAME_SET: Set<String> = X_TOOL_NAMES.toSet()

        /** Memory / chat-history tools (ENC-985 single source for vault/taint groupings). */
        val MEMORY_TOOLS: List<ToolDefinition> =
            listOf(SEARCH_CHAT_HISTORY, SEARCH_CHAT, GET_MESSAGE_CONTEXT, MANAGE_MEMORIES)

        /** Names of [MEMORY_TOOLS]. */
        val MEMORY_TOOL_NAMES: List<String> = MEMORY_TOOLS.map { it.name }

        /** [MEMORY_TOOL_NAMES] as a set. */
        val MEMORY_TOOL_NAME_SET: Set<String> = MEMORY_TOOL_NAMES.toSet()

        /** Media generation tools (ENC-985 single source for network/taint groupings). */
        val MEDIA_TOOLS: List<ToolDefinition> = listOf(GENERATE_IMAGE, GENERATE_VIDEO, GENERATE_MUSIC)

        /** Names of [MEDIA_TOOLS]. */
        val MEDIA_TOOL_NAMES: List<String> = MEDIA_TOOLS.map { it.name }

        /** [MEDIA_TOOL_NAMES] as a set. */
        val MEDIA_TOOL_NAME_SET: Set<String> = MEDIA_TOOL_NAMES.toSet()

        /** True when [names] contains any member of the coding family. */
        fun hasCodingFamily(names: Collection<String>): Boolean = names.any { it in CODING_TOOL_NAME_SET }

        /**
         * ENC-974 family-expansion policy: when [activatedNames] contains any coding tool,
         * append the remaining family in [CODING_TOOL_NAMES] order (matched names first), so
         * discovering a single coding tool activates the whole family. Non-coding activations
         * pass through unchanged. Idempotent: expanding an already-expanded list is a no-op
         * beyond de-duplication by the caller.
         */
        fun expandCodingFamily(activatedNames: List<String>): List<String> {
            if (!hasCodingFamily(activatedNames)) return activatedNames
            val matched = activatedNames.toSet()
            return activatedNames + CODING_TOOL_NAMES.filterNot { it in matched }
        }

        val ALL_TOOLS =
            listOf(
                SEARCH_TOOLS,
                READ_CONTEXT_REFERENCE,
                WEB_SEARCH,
                WEB_EXTRACT,
                ATTACHED_IMAGE_INSPECT,
                SEARCH_CHAT_HISTORY,
                SEARCH_CHAT,
                GET_MESSAGE_CONTEXT,
                MANAGE_MEMORIES,
                START_ARTIFACT,
                APPEND_BLOCKS,
                SEARCH_CURRENT_ARTIFACT,
                X_SEARCH,
                GENERATE_IMAGE,
                GENERATE_VIDEO,
                GENERATE_MUSIC,
                X_GET_THREAD,
                X_TRENDING,
                X_USER_TWEETS,
                X_MENTION_SEARCH,
            ) + CODING_TOOLS

        /**
         * Pseudo-tool for the legacy single-call document generation path. Not in
         * [ALL_TOOLS] (it never appears in chat catalogs); generation scope must
         * still resolve it so every registry is covered (ENC-701).
         */
        val GENERATE_ARTIFACT =
            ToolDefinition(
                name = "generate_artifact",
                description =
                    "Generate a downloadable document (PDF or Word) from markdown content in a single call.",
                parametersClass = GenerateArtifactParams::class,
                displayName = "Generating document...",
            )

        /**
         * Every tool registry generation must cover: chat tools, profile-analysis
         * tools, pseudo-tool. Lazy: eager init would create a class-init cycle
         * (ProfileAnalysisTools constructs ToolDefinitions whose companion init
         * would read the still-null ALL_PROFILE_TOOLS when ProfileAnalysisTools
         * is touched first).
         */
        val ALL_GENERATED_TOOLS: List<ToolDefinition> by lazy {
            ALL_TOOLS + ProfileAnalysisTools.ALL_PROFILE_TOOLS + GENERATE_ARTIFACT
        }

        fun fromName(name: String): ToolDefinition? = ALL_TOOLS.find { it.name == name }

        fun fromNameInGenerationScope(name: String): ToolDefinition? =
            fromName(name) ?: ProfileAnalysisTools.fromName(name)
                ?: GENERATE_ARTIFACT.takeIf { it.name == name }
    }
}

private fun JsonObject.firstEnumValue(): JsonElement? = (this["enum"] as? JsonArray)?.firstOrNull()

private fun JsonElement.exampleLiteral(): String =
    when (this) {
        is JsonPrimitive -> content
        else -> toString()
    }
