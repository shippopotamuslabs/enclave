package com.browntowndev.enclave.application.services.chat

import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction

/**
 * One tool family's static system-prompt hint (ENC-975).
 *
 * [anchorToolNames] is the gate: the hint renders exactly when the catalog
 * contains any anchor — the same condition that puts the family in the
 * preparer's catalog — so a hint can never advertise tools this chat cannot
 * discover. [renderHintText] receives the anchors present in the catalog
 * (for families whose text names only the kinds present) plus the current
 * chat id when the caller allows the volatile chat-id line (memory family,
 * non-compact envelope/LiteRT only; every other caller passes null so hints
 * stay static). [activationTerms] are the exact discovery queries named in
 * the hint text; each must be a verbatim substring of the rendered text and
 * is pinned against BM25 at the shipped thresholds by
 * HiddenFamilyToolSearchBatteryTest (infrastructure/data).
 */
internal data class ToolFamilyPromptHint(
    val id: String,
    val heading: String,
    val anchorToolNames: List<String>,
    val activationTerms: List<String>,
    val renderHintText: (presentAnchorNames: Set<String>, currentChatId: String?) -> String,
)

/**
 * Family registry for static tool-capability hints (ENC-975). The composer
 * only joins [blocksForCatalog]; a future family is one more row here.
 */
internal object ToolFamilyPromptHints {
    val ALL: List<ToolFamilyPromptHint> =
        listOf(
            ToolFamilyPromptHint(
                id = "coding",
                heading = "# CODING TOOLS:",
                // Full family as anchors: any coding member in the catalog gates the hint
                // on, exactly ToolDefinition.hasCodingFamily (CODING_TOOL_NAME_SET).
                anchorToolNames = ToolDefinition.CODING_TOOL_NAMES,
                activationTerms = listOf(ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY),
                renderHintText = { _, _ -> SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT },
            ),
            ToolFamilyPromptHint(
                id = "memory",
                heading = "# CONVERSATION MEMORY TOOLS:",
                anchorToolNames = listOf(ToolDefinition.SEARCH_CHAT_HISTORY.name),
                activationTerms =
                    listOf(
                        "manage memories",
                        "search chat history",
                        "search messages in a specific chat",
                        "get surrounding message context",
                    ),
                renderHintText = { _, currentChatId ->
                    buildString {
                        append(MEMORY_HINT_TEXT)
                        if (currentChatId != null) {
                            append(
                                "\nThe current chat ID is \"$currentChatId\". " +
                                    "Use this chat_id with ${ToolDefinition.SEARCH_CHAT.name} after activation.",
                            )
                        }
                    }
                },
            ),
            ToolFamilyPromptHint(
                id = "x",
                heading = "# X COMPANION TOOLS:",
                anchorToolNames =
                    listOf(
                        ToolDefinition.X_GET_THREAD.name,
                        ToolDefinition.X_TRENDING.name,
                        ToolDefinition.X_USER_TWEETS.name,
                        ToolDefinition.X_MENTION_SEARCH.name,
                    ),
                activationTerms =
                    listOf(
                        "fetch a full X thread",
                        "see what is trending",
                        "list a user's recent tweets",
                        "search mentions of a user",
                    ),
                renderHintText = { _, _ -> X_HINT_TEXT },
            ),
            ToolFamilyPromptHint(
                id = "media",
                heading = "# MEDIA GENERATION TOOLS:",
                anchorToolNames =
                    listOf(
                        ToolDefinition.GENERATE_IMAGE.name,
                        ToolDefinition.GENERATE_VIDEO.name,
                        ToolDefinition.GENERATE_MUSIC.name,
                    ),
                activationTerms =
                    listOf(
                        "generate an image",
                        "generate a video",
                        "generate music",
                    ),
                renderHintText = { presentAnchorNames, _ -> mediaHintText(presentAnchorNames) },
            ),
        )

    /** Rendered hint blocks for every family gated on by [toolCatalog], in registry order. */
    fun blocksForCatalog(
        toolCatalog: List<ToolCatalogEntry>,
        currentChatId: String?,
    ): List<String> {
        val catalogNames = toolCatalog.mapTo(mutableSetOf()) { it.name }
        return ALL.mapNotNull { hint ->
            val presentAnchors = hint.anchorToolNames.filter { it in catalogNames }.toSet()
            if (presentAnchors.isEmpty()) {
                null
            } else {
                buildString {
                    append(hint.heading)
                    append("\n")
                    append(hint.renderHintText(presentAnchors, currentChatId))
                }
            }
        }
    }

    @Suppress("MaxLineLength")
    private const val MEMORY_HINT_TEXT =
        "You can save and search long-term memories and the user's other chats. " +
            "If the user asks you to remember something or refers to a past conversation or a personal fact " +
            "not in your current context, search your tools for manage memories, search chat history, " +
            "search messages in a specific chat, or get surrounding message context instead of guessing " +
            "or saying you do not remember."

    @Suppress("MaxLineLength")
    private const val X_HINT_TEXT =
        "Beyond X search, you can fetch a full X thread, see what is trending, " +
            "list a user's recent tweets, and search mentions of a user. " +
            "If the user shares a tweet link or asks about any of these, " +
            "search your tools for the matching capability."

    /** Anchor tool name -> (kind noun in the lead sentence, activation term) for media kinds. */
    private val MEDIA_KINDS =
        listOf(
            ToolDefinition.GENERATE_IMAGE.name to ("images" to "generate an image"),
            ToolDefinition.GENERATE_VIDEO.name to ("videos" to "generate a video"),
            ToolDefinition.GENERATE_MUSIC.name to ("music" to "generate music"),
        )

    private fun mediaHintText(presentAnchorNames: Set<String>): String {
        val presentKinds = MEDIA_KINDS.filter { (anchor, _) -> anchor in presentAnchorNames }
        val kindNouns = presentKinds.map { it.second.first }
        val activationTerms = presentKinds.map { it.second.second }
        return "You can generate ${joinWithOr(kindNouns)}. " +
            "If the user asks you to create, draw, render, or compose media, search your tools for the " +
            "matching generation tool if it is not already active (${joinWithOr(activationTerms)})."
    }

    private fun joinWithOr(parts: List<String>): String =
        when (parts.size) {
            0 -> ""
            1 -> parts.single()
            else -> parts.dropLast(1).joinToString(", ") + " or " + parts.last()
        }
}
