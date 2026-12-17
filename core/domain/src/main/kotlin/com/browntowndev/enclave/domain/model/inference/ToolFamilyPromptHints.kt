package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction

/**
 * One tool family's static system-prompt hint (ENC-975).
 *
 * [anchorToolNames] is the gate: the hint renders exactly when the catalog
 * contains any anchor — the same condition that puts the family in the
 * preparer's catalog — so a hint can never advertise tools this chat cannot
 * discover. [renderHintText] receives only the anchors present in the
 * catalog (for families whose text names only the kinds present); volatile
 * per-chat data (e.g. the memory family's chat-id line) never flows through
 * this generic renderer — the prompt composer appends it explicitly.
 * [activationTerms] are the exact discovery queries named in the hint text;
 * each must be a verbatim substring of the rendered text and is pinned
 * against BM25 at the shipped thresholds by HiddenFamilyToolSearchBatteryTest
 * (infrastructure/data), which reads the term lists from here.
 */
data class ToolFamilyPromptHint(
    val id: String,
    val title: String,
    val anchorToolNames: List<String>,
    val activationTerms: List<String>,
    val renderHintText: (presentAnchorNames: Set<String>) -> String,
)

/**
 * One rendered family hint for a catalog: the family's semantic [title]
 * and its rendered [text], with no presentation formatting applied. The
 * prompt composer formats the heading line when it joins the block into
 * the system prompt.
 */
data class ToolFamilyHintBlock(
    val familyId: String,
    val title: String,
    val text: String,
)

/**
 * Family registry for static tool-capability hints (ENC-975). Owned by
 * domain (like [ToolDiscoveryInstruction]) because the anchor lists are
 * also the preparer's eligibility groupings and the infrastructure
 * tool-search batteries pin the activation terms; the composer in
 * :core:application only joins [blocksForCatalog]. A future family is one
 * more row in [ALL] plus its named lists here.
 */
object ToolFamilyPromptHints {
    const val CODING_FAMILY_ID = "coding"
    const val MEMORY_FAMILY_ID = "memory"
    const val X_FAMILY_ID = "x"
    const val MEDIA_FAMILY_ID = "media"

    /** Memory anchor: the single gate, keeping pre-registry semantics. */
    val MEMORY_TOOL_NAMES: List<String> = listOf(ToolDefinition.SEARCH_CHAT_HISTORY.name)

    /**
     * X companion anchors. Deliberately excludes [ToolDefinition.X_SEARCH]
     * (search_x_recent): that tool is the base X capability the hint refers
     * to with "Beyond X search"; the companions are the hidden family.
     */
    val X_COMPANION_TOOL_NAMES: List<String> =
        listOf(
            ToolDefinition.X_GET_THREAD.name,
            ToolDefinition.X_TRENDING.name,
            ToolDefinition.X_USER_TWEETS.name,
            ToolDefinition.X_MENTION_SEARCH.name,
        )

    /** One media generation kind: catalog anchor, lead-sentence noun, activation term. */
    data class MediaKind(
        val toolName: String,
        val kindNoun: String,
        val activationTerm: String,
    )

    /** Media kind -> tool name mapping; also the media eligibility anchors. */
    val MEDIA_KINDS: List<MediaKind> =
        listOf(
            MediaKind(ToolDefinition.GENERATE_IMAGE.name, "images", "generate an image"),
            MediaKind(ToolDefinition.GENERATE_VIDEO.name, "videos", "generate a video"),
            MediaKind(ToolDefinition.GENERATE_MUSIC.name, "music", "generate music"),
        )

    /** Media anchor tool names, in [MEDIA_KINDS] order. */
    val MEDIA_TOOL_NAMES: List<String> = MEDIA_KINDS.map { it.toolName }

    val MEMORY_ACTIVATION_TERMS: List<String> =
        listOf(
            "manage memories",
            "search chat history",
            "search messages in a specific chat",
            "get surrounding message context",
        )

    /** X companion activation terms, in [X_COMPANION_TOOL_NAMES] order. */
    val X_ACTIVATION_TERMS: List<String> =
        listOf(
            "fetch a full X thread",
            "see what is trending",
            "list a user's recent tweets",
            "search mentions of a user",
        )

    /** Media activation terms, in [MEDIA_KINDS] order. */
    val MEDIA_ACTIVATION_TERMS: List<String> = MEDIA_KINDS.map { it.activationTerm }

    /**
     * Static CAC coding-tools hint (ENC-974), rendered whenever the catalog
     * carries the coding family. The embedded discovery query is
     * [ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY], shared with the
     * tool-search batteries so the two cannot drift.
     */
    val CODING_HINT_TEXT: String =
        "You have access to a remote coding environment: a cloud sandbox where you can run commands " +
            "and edit files in a real project workspace, through the coding tools. " +
            "If the user mentions coding, working on a code project or repository, building or testing " +
            "software, running a script or command, or anything else that needs a computer to execute " +
            "work, use the coding tools: if start_coding_session is not already callable, first call " +
            "tool_discovery_tool with the query ${ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY} " +
            "(this activates the whole coding family), then call start_coding_session. " +
            "Do not tell the user you cannot run code or that you lack computer tools before making that search."

    /** Built from [MEMORY_ACTIVATION_TERMS] so prose and battery queries cannot drift. */
    val MEMORY_HINT_TEXT: String =
        "You can save and search long-term memories and the user's other chats. " +
            "If the user asks you to remember something or refers to a past conversation or a personal fact " +
            "not in your current context, search your tools for ${joinWithCommaOr(MEMORY_ACTIVATION_TERMS)} " +
            "instead of guessing or saying you do not remember."

    /** Built from [X_ACTIVATION_TERMS] so prose and battery queries cannot drift. */
    val X_HINT_TEXT: String =
        "Beyond X search, you can ${joinWithCommaAnd(X_ACTIVATION_TERMS)}. " +
            "If the user shares a tweet link or asks about any of these, " +
            "search your tools for the matching capability."

    val ALL: List<ToolFamilyPromptHint> =
        listOf(
            ToolFamilyPromptHint(
                id = CODING_FAMILY_ID,
                title = "Coding tools",
                // Full family as anchors: any coding member in the catalog gates the hint
                // on, exactly ToolDefinition.hasCodingFamily (CODING_TOOL_NAME_SET).
                anchorToolNames = ToolDefinition.CODING_TOOL_NAMES,
                activationTerms = listOf(ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY),
                renderHintText = { CODING_HINT_TEXT },
            ),
            ToolFamilyPromptHint(
                id = MEMORY_FAMILY_ID,
                title = "Conversation memory tools",
                anchorToolNames = MEMORY_TOOL_NAMES,
                activationTerms = MEMORY_ACTIVATION_TERMS,
                renderHintText = { MEMORY_HINT_TEXT },
            ),
            ToolFamilyPromptHint(
                id = X_FAMILY_ID,
                title = "X companion tools",
                anchorToolNames = X_COMPANION_TOOL_NAMES,
                activationTerms = X_ACTIVATION_TERMS,
                renderHintText = { X_HINT_TEXT },
            ),
            ToolFamilyPromptHint(
                id = MEDIA_FAMILY_ID,
                title = "Media generation tools",
                anchorToolNames = MEDIA_TOOL_NAMES,
                activationTerms = MEDIA_ACTIVATION_TERMS,
                renderHintText = { presentAnchorNames -> mediaHintText(presentAnchorNames) },
            ),
        )

    /** Rendered hint blocks for every family gated on by [toolCatalog], in registry order. */
    fun blocksForCatalog(toolCatalog: List<ToolCatalogEntry>): List<ToolFamilyHintBlock> {
        val catalogNames = toolCatalog.mapTo(mutableSetOf()) { it.name }
        return ALL.mapNotNull { hint ->
            val presentAnchors = hint.anchorToolNames.filter { it in catalogNames }.toSet()
            if (presentAnchors.isEmpty()) {
                null
            } else {
                ToolFamilyHintBlock(
                    familyId = hint.id,
                    title = hint.title,
                    text = hint.renderHintText(presentAnchors),
                )
            }
        }
    }

    private fun mediaHintText(presentAnchorNames: Set<String>): String {
        val presentKinds = MEDIA_KINDS.filter { it.toolName in presentAnchorNames }
        val kindNouns = presentKinds.map { it.kindNoun }
        val activationTerms = presentKinds.map { it.activationTerm }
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

    private fun joinWithCommaOr(parts: List<String>): String =
        when (parts.size) {
            0 -> ""
            1 -> parts.single()
            else -> parts.dropLast(1).joinToString(", ") + ", or " + parts.last()
        }

    private fun joinWithCommaAnd(parts: List<String>): String =
        when (parts.size) {
            0 -> ""
            1 -> parts.single()
            else -> parts.dropLast(1).joinToString(", ") + ", and " + parts.last()
        }
}
