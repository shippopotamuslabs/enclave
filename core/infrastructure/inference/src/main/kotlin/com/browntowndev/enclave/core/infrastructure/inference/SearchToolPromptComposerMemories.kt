package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory

internal const val MAX_COMPACT_CORE_MEMORY_ITEMS = 4
internal const val MAX_COMPACT_MEMORY_LINE_CHARS = 120

internal fun formatCoreMemories(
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

internal fun compactCoreMemoryLimit(
    compact: Boolean,
    fullSize: Int,
): Int = if (compact) MAX_COMPACT_CORE_MEMORY_ITEMS else fullSize

internal fun remainingCompactCoreMemoryLimit(
    compact: Boolean,
    identitySize: Int,
    preferencesSize: Int,
): Int =
    if (compact) {
        (MAX_COMPACT_CORE_MEMORY_ITEMS - identitySize).coerceAtLeast(0)
    } else {
        preferencesSize
    }

internal fun coreMemorySectionBlock(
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

internal fun formatMemoryLine(
    content: String,
    compact: Boolean,
): String {
    if (!compact || content.length <= MAX_COMPACT_MEMORY_LINE_CHARS) {
        return content
    }
    return content.take(MAX_COMPACT_MEMORY_LINE_CHARS).trimEnd() + "…"
}

internal fun formatPsychProfile(memories: List<Memory>): String {
    val profile = memories.filter { it.category == MemoryCategory.PSYCH_PROFILE }
    if (profile.isEmpty()) return ""

    return buildString {
        append("# PSYCHOLOGICAL PROFILE:\n")
        append("This dense profile was generated from the user's own AI conversation history. ")
        append("Use it to calibrate depth, framing, and engagement — do not reference it explicitly unless asked.\n")
        profile.forEach { append("${it.content}\n") }
    }.trim()
}

internal fun formatRetrievedMemories(memories: List<Memory>): String {
    if (memories.isEmpty()) return ""

    return buildString {
        append("# RELEVANT FACTS & CONTEXT:\n")
        append("The following information was retrieved from your long-term memory as relevant to the current conversation:\n")
        memories.forEach { append("- ${it.content}\n") }
    }.trim()
}

internal fun formatRetrievedSearchResults(results: String?): String {
    if (results.isNullOrBlank()) return ""
    return """
# RELEVANT WEB SEARCH RESULTS:
The following search results were automatically retrieved based on the user's query:
$results
        """.trimIndent()
}

internal fun formatRetrievedXSearchResults(results: String?): String {
    if (results.isNullOrBlank()) return ""
    return """
# RELEVANT X SEARCH RESULTS:
The following X search results were automatically retrieved based on the user's query:
$results
        """.trimIndent()
}
