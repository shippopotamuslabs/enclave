package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction

/**
 * A hidden tool family (ENC-975): a grouping of discoverable tools whose
 * capability the system prompt advertises statically.
 *
 * Domain owns ONLY the types, the tool membership (derived from
 * [ToolDefinition]), the catalog gating, and the activation terms — the
 * search contract pinned by the infrastructure/data battery, which cannot
 * depend on infrastructure:inference (that is why the terms live here).
 * Titles, hint prose, and rendering live with the prompt composer in
 * infrastructure:inference.
 *
 * [anchorToolNames] is the gate: a family is present exactly when the
 * catalog contains any anchor — the same condition that puts the family
 * in the preparer's catalog — so a hint can never advertise tools this
 * chat cannot discover. [activationTerms] are the exact discovery queries
 * named in the rendered hint text; each must be a verbatim substring of
 * that text.
 */
enum class ToolFamily(
    val anchorToolNames: List<String>,
    val activationTerms: List<String>,
) {
    CODING(
        anchorToolNames = ToolDefinition.CODING_TOOL_NAMES,
        activationTerms = listOf(ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY),
    ),
    MEMORY(
        anchorToolNames = listOf(ToolDefinition.SEARCH_CHAT_HISTORY.name),
        activationTerms =
            listOf(
                "manage memories",
                "search chat history",
                "search messages in a specific chat",
                "get surrounding message context",
            ),
    ),

    /**
     * X companion anchors: the tools carrying [ToolCategory.X_COMPANION].
     * [ToolDefinition.X_SEARCH] (search_x_recent) deliberately does not
     * carry that category: it is the base X capability the hint refers to
     * with "Beyond X search"; the companions are the hidden family.
     */
    X_COMPANION(
        anchorToolNames = ToolDefinition.X_COMPANION_TOOL_NAME_SET.toList(),
        activationTerms =
            listOf(
                "fetch a full X thread",
                "see what is trending",
                "list a user's recent tweets",
                "search mentions of a user",
            ),
    ),
    MEDIA(
        anchorToolNames = ToolDefinition.MEDIA_TOOL_NAME_SET.toList(),
        activationTerms =
            listOf(
                "generate an image",
                "generate a video",
                "generate music",
            ),
    ),
    LIBRARY(
        anchorToolNames = ToolDefinition.LIBRARY_TOOL_NAME_SET.toList(),
        activationTerms =
            listOf(
                "search for a saved document",
                "list my recent documents",
                "attach a library document to this chat",
            ),
    ),
    ;

    /** This family's anchors present in [catalogNames], in anchor order. */
    fun presentAnchorsIn(catalogNames: Set<String>): Set<String> =
        anchorToolNames.filterTo(linkedSetOf()) { it in catalogNames }

    companion object {
        /**
         * Every family gated on by [toolCatalog] paired with its present
         * anchors, in enum entry order. Families with no anchor in the
         * catalog are omitted.
         */
        fun familiesIn(toolCatalog: List<ToolCatalogEntry>): List<Pair<ToolFamily, Set<String>>> {
            val catalogNames = toolCatalog.mapTo(mutableSetOf()) { it.name }
            return entries.mapNotNull { family ->
                val present = family.presentAnchorsIn(catalogNames)
                if (present.isEmpty()) null else family to present
            }
        }
    }
}
