package com.browntowndev.enclave.core.infrastructure.data.profile.parse

import com.browntowndev.enclave.application.port.profile.ConversationExportParserPort

/**
 * Picks the right [ConversationExportParserPort] for a given zip entry.
 *
 * Each parser's [canHandle] is asked in priority order. [GenericFallbackParser] is last.
 */
class ProviderExportDetector(
    private val parsers: List<ConversationExportParserPort>,
    private val fallback: GenericFallbackParser,
) {
    fun detect(
        entryName: String,
        contentPreview: String,
    ): ConversationExportParserPort? {
        val specific = parsers.firstOrNull { it.canHandle(entryName, contentPreview) }
        if (specific != null) return specific
        if (fallback.canHandle(entryName, contentPreview)) return fallback
        return null
    }

    companion object {
        /** Content preview length to pass into [canHandle]. */
        const val PREVIEW_CHARS = 512
    }
}
