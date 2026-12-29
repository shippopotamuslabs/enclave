package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.cac.LivingDocumentContract
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolFamily
import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction

/**
 * One rendered family hint for a catalog: its [family], semantic [title],
 * and rendered [text], with no presentation formatting applied. The prompt
 * composer formats the heading line when it joins the block into the
 * system prompt.
 */
data class ToolFamilyHintBlock(
    val family: ToolFamily,
    val title: String,
    val text: String,
)

/**
 * Renders the static system-prompt hints for each [ToolFamily] (ENC-975).
 *
 * Domain owns the family types, membership, gating, and activation terms
 * ([ToolFamily]); the titles, hint prose, and rendering live here with
 * the prompt composer. Volatile per-chat data (e.g. the memory family's
 * chat-id line) never flows through this renderer — the prompt composer
 * appends it explicitly.
 */
object ToolFamilyHintRenderer {
    private val TITLES =
        mapOf(
            ToolFamily.CODING to "Coding tools",
            ToolFamily.MEMORY to "Conversation memory tools",
            ToolFamily.X_COMPANION to "X companion tools",
            ToolFamily.MEDIA to "Media generation tools",
            ToolFamily.LIBRARY to "Library document tools",
        )

    /** The semantic title of [family]'s hint block. */
    fun titleFor(family: ToolFamily): String = TITLES.getValue(family)

    /**
     * Static CAC coding-tools hint (ENC-974), rendered whenever the catalog
     * carries the coding family. The embedded discovery query is
     * [ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY], shared with the
     * tool-search batteries so the two cannot drift.
     */
    val CODING_HINT_TEXT: String =
        "You have coding tools. " +
            "If ${ToolDefinition.START_CODING_SESSION.name} is not callable, " +
            "call ${ToolDefinition.SEARCH_TOOLS.name} with the query " +
            "${ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY}, then start it. " +
            "If the user names an environment or project, " +
            "call ${ToolDefinition.LIST_CODING_ENVIRONMENTS.name} first, " +
            "confirm it is published; pass explicit values. " +
            "For documents, use curated environments; before HTML, read " +
            "${LivingDocumentContract.CONTRACT_PATH} and include its rules in the task. " +
            "Starting takes several minutes: keep polling ${ToolDefinition.CODING_SESSION_STATUS.name} " +
            "until usable, failed, or stopped; report failures plainly."

    /** Built from [ToolFamily.MEMORY] activation terms so prose and battery queries cannot drift. */
    val MEMORY_HINT_TEXT: String =
        "You can save and search long-term memories and the user's other chats. " +
            "If the user asks you to remember something or refers to a past conversation or a personal fact " +
            "not in your current context, search your tools for ${joinWithCommaOr(ToolFamily.MEMORY.activationTerms)} " +
            "instead of guessing or saying you do not remember."

    /** Built from [ToolFamily.LIBRARY] activation terms so prose and battery queries cannot drift. */
    val LIBRARY_HINT_TEXT: String =
        "You can open the user's saved Library documents in this chat. " +
            "If the user refers to a document saved earlier or asks you to update one, " +
            "search your tools for ${joinWithCommaOr(ToolFamily.LIBRARY.activationTerms)} " +
            "instead of guessing which document they mean."

    /** Built from [ToolFamily.X_COMPANION] activation terms so prose and battery queries cannot drift. */
    val X_HINT_TEXT: String =
        "Beyond X search, you can ${joinWithCommaAnd(ToolFamily.X_COMPANION.activationTerms)}. " +
            "If the user shares a tweet link or asks about any of these, " +
            "search your tools for the matching capability."

    /** Media generation kind noun per anchor tool name, in [ToolFamily.MEDIA] anchor order. */
    private val MEDIA_KIND_NOUNS =
        mapOf(
            ToolDefinition.GENERATE_IMAGE.name to "images",
            ToolDefinition.GENERATE_VIDEO.name to "videos",
            ToolDefinition.GENERATE_MUSIC.name to "music",
        )

    /** Rendered hint blocks for every family gated on by [toolCatalog], in enum order. */
    fun blocksForCatalog(toolCatalog: List<ToolCatalogEntry>): List<ToolFamilyHintBlock> =
        ToolFamily.familiesIn(toolCatalog).map { (family, presentAnchors) ->
            ToolFamilyHintBlock(
                family = family,
                title = titleFor(family),
                text = hintTextFor(family, presentAnchors),
            )
        }

    private fun hintTextFor(
        family: ToolFamily,
        presentAnchors: Set<String>,
    ): String =
        when (family) {
            ToolFamily.CODING -> CODING_HINT_TEXT
            ToolFamily.MEMORY -> MEMORY_HINT_TEXT
            ToolFamily.X_COMPANION -> X_HINT_TEXT
            ToolFamily.MEDIA -> mediaHintText(presentAnchors)
            ToolFamily.LIBRARY -> LIBRARY_HINT_TEXT
        }

    private fun mediaHintText(presentAnchorNames: Set<String>): String {
        val presentKinds =
            ToolFamily.MEDIA.anchorToolNames
                .zip(ToolFamily.MEDIA.activationTerms)
                .filter { (toolName, _) -> toolName in presentAnchorNames }
        val kindNouns = presentKinds.map { (toolName, _) -> MEDIA_KIND_NOUNS.getValue(toolName) }
        val activationTerms = presentKinds.map { (_, term) -> term }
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
