package com.browntowndev.enclave.domain.model.inference

/**
 * Family groupings derived from the [ToolDefinition] companion members
 * (ENC-985 single source). They live in this file as companion extensions
 * because the companion itself is at detekt's LargeClass limit; call sites
 * still read them as `ToolDefinition.<GROUPING>`.
 */

/**
 * The gate-handled coding pair: start/stop are handled by the inference
 * host gate (ENC-392/395), not by the coding tool executor.
 */
val ToolDefinition.Companion.GATE_HANDLED_CODING_TOOLS: List<ToolDefinition>
    get() = listOf(ToolDefinition.START_CODING_SESSION, ToolDefinition.STOP_CODING_SESSION)

/**
 * Coding tools routed to the coding tool executor (the whole family except
 * the gate-handled pair in [ToolDefinition.GATE_HANDLED_CODING_TOOLS]). The
 * single source for executor routing (ENC-985).
 */
val ToolDefinition.Companion.EXECUTOR_BACKED_CODING_TOOLS: List<ToolDefinition>
    get() = ToolDefinition.CODING_TOOLS.filter { it !in ToolDefinition.GATE_HANDLED_CODING_TOOLS }

/** Names of [ToolDefinition.EXECUTOR_BACKED_CODING_TOOLS], in family order. */
val ToolDefinition.Companion.EXECUTOR_BACKED_CODING_TOOL_NAMES: List<String>
    get() = ToolDefinition.EXECUTOR_BACKED_CODING_TOOLS.map { it.name }

/** [ToolDefinition.EXECUTOR_BACKED_CODING_TOOL_NAMES] as a set, for executor routing membership checks. */
val ToolDefinition.Companion.EXECUTOR_BACKED_CODING_TOOL_NAME_SET: Set<String>
    get() = ToolDefinition.EXECUTOR_BACKED_CODING_TOOL_NAMES.toSet()

/** Web tools (ENC-985 single source for network/taint groupings). */
val ToolDefinition.Companion.WEB_TOOLS: List<ToolDefinition>
    get() = listOf(ToolDefinition.WEB_SEARCH, ToolDefinition.WEB_EXTRACT)

/** Names of [ToolDefinition.WEB_TOOLS]. */
val ToolDefinition.Companion.WEB_TOOL_NAMES: List<String>
    get() = ToolDefinition.WEB_TOOLS.map { it.name }

/** [ToolDefinition.WEB_TOOL_NAMES] as a set. */
val ToolDefinition.Companion.WEB_TOOL_NAME_SET: Set<String>
    get() = ToolDefinition.WEB_TOOL_NAMES.toSet()

/** X tools: search plus the four companions (ENC-985 single source for network/taint groupings). */
val ToolDefinition.Companion.X_TOOLS: List<ToolDefinition>
    get() =
        listOf(
            ToolDefinition.X_SEARCH,
            ToolDefinition.X_GET_THREAD,
            ToolDefinition.X_TRENDING,
            ToolDefinition.X_USER_TWEETS,
            ToolDefinition.X_MENTION_SEARCH,
        )

/** Names of [ToolDefinition.X_TOOLS]. */
val ToolDefinition.Companion.X_TOOL_NAMES: List<String>
    get() = ToolDefinition.X_TOOLS.map { it.name }

/** [ToolDefinition.X_TOOL_NAMES] as a set. */
val ToolDefinition.Companion.X_TOOL_NAME_SET: Set<String>
    get() = ToolDefinition.X_TOOL_NAMES.toSet()

/** Memory / chat-history tools (ENC-985 single source for vault/taint groupings). */
val ToolDefinition.Companion.MEMORY_TOOLS: List<ToolDefinition>
    get() =
        listOf(
            ToolDefinition.SEARCH_CHAT_HISTORY,
            ToolDefinition.SEARCH_CHAT,
            ToolDefinition.GET_MESSAGE_CONTEXT,
            ToolDefinition.MANAGE_MEMORIES,
        )

/** Names of [ToolDefinition.MEMORY_TOOLS]. */
val ToolDefinition.Companion.MEMORY_TOOL_NAMES: List<String>
    get() = ToolDefinition.MEMORY_TOOLS.map { it.name }

/** [ToolDefinition.MEMORY_TOOL_NAMES] as a set. */
val ToolDefinition.Companion.MEMORY_TOOL_NAME_SET: Set<String>
    get() = ToolDefinition.MEMORY_TOOL_NAMES.toSet()

/** Media generation tools (ENC-985 single source for network/taint groupings). */
val ToolDefinition.Companion.MEDIA_TOOLS: List<ToolDefinition>
    get() = listOf(ToolDefinition.GENERATE_IMAGE, ToolDefinition.GENERATE_VIDEO, ToolDefinition.GENERATE_MUSIC)

/** Names of [ToolDefinition.MEDIA_TOOLS]. */
val ToolDefinition.Companion.MEDIA_TOOL_NAMES: List<String>
    get() = ToolDefinition.MEDIA_TOOLS.map { it.name }

/** [ToolDefinition.MEDIA_TOOL_NAMES] as a set. */
val ToolDefinition.Companion.MEDIA_TOOL_NAME_SET: Set<String>
    get() = ToolDefinition.MEDIA_TOOL_NAMES.toSet()

/**
     * Pseudo-tool for the legacy single-call document generation path. Not in
     * [ALL_TOOLS] (it never appears in chat catalogs); generation scope must
     * still resolve it so every registry is covered (ENC-701).
     */
val ToolDefinition.Companion.GENERATE_ARTIFACT: ToolDefinition
    get() =
        ToolDefinition(
            name = "generate_artifact",
            description =
                "Generate a downloadable document (PDF or Word) from markdown content in a single call.",
            parametersClass = GenerateArtifactParams::class,
            displayName = "Generating document...",
        )

/** True when [names] contains any member of the coding family. */
fun ToolDefinition.Companion.hasCodingFamily(names: Collection<String>): Boolean = names.any { it in ToolDefinition.CODING_TOOL_NAME_SET }

/**
     * ENC-974 family-expansion policy: when [activatedNames] contains any coding tool,
     * append the remaining family in [ToolDefinition.CODING_TOOL_NAMES] order (matched names first), so
     * discovering a single coding tool activates the whole family. Non-coding activations
     * pass through unchanged. Idempotent: expanding an already-expanded list is a no-op
     * beyond de-duplication by the caller.
     */
fun ToolDefinition.Companion.expandCodingFamily(activatedNames: List<String>): List<String> {
    if (!ToolDefinition.hasCodingFamily(activatedNames)) return activatedNames
    val matched = activatedNames.toSet()
    return activatedNames + ToolDefinition.CODING_TOOL_NAMES.filterNot { it in matched }
}
