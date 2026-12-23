package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.domain.model.inference.AgentLoopWireKeys

/**
 * Strips harness-internal payloads that must never appear in user-visible assistant text.
 * Only excises matched infrastructure spans; never trims or collapses arbitrary whitespace.
 */
object HarnessOutputSanitizer {
    private val systemContextBlock =
        Regex(
            """${Regex.escape(AgentLoopWireKeys.SYSTEM_CONTEXT_PREFIX)}.*?</system_context>""",
            RegexOption.DOT_MATCHES_ALL,
        )

    fun sanitize(text: String): String {
        var sanitized = text
        sanitized = systemContextBlock.replace(sanitized, "")
        sanitized = stripLegacyAgentBlocks(sanitized)
        sanitized = stripAgentJsonBlocks(sanitized)
        return sanitized
    }

    /**
     * Incremental sanitizer for streamed provider tokens. Holds back suffixes that may be the
     * start of an infrastructure marker split across chunks.
     */
    class StreamBuffer {
        private val pending = StringBuilder()

        // Appends run on the model-turn producer coroutine while resets arrive
        // from the event collector coroutine; each operation must be atomic
        // or a reset landing mid-append corrupts the pending-length math.
        private val lock = Any()

        fun append(chunk: String): String {
            if (chunk.isEmpty()) {
                return ""
            }
            return synchronized(lock) {
                pending.append(chunk)
                drainEmitSafePrefix()
            }
        }

        fun flush(): String =
            synchronized(lock) {
                val remaining = pending.toString()
                pending.clear()
                sanitize(remaining)
            }

        fun reset() {
            synchronized(lock) { pending.clear() }
        }

        private fun drainEmitSafePrefix(): String {
            val safeEnd = findSafeEmitEnd(pending.toString())
            if (safeEnd <= 0) {
                return ""
            }
            val toEmit = pending.substring(0, safeEnd)
            pending.delete(0, safeEnd)
            return sanitize(toEmit)
        }
    }

    private fun findSafeEmitEnd(text: String): Int {
        if (text.isEmpty()) {
            return 0
        }
        var safeEnd = text.length
        safeEnd =
            holdBackIncompleteSystemContext(
                text = text,
                safeEnd = safeEnd,
            )
        safeEnd =
            holdBackLegacyAgentMarker(
                text = text,
                safeEnd = safeEnd,
            )
        val incompleteJson =
            findIncompleteJson(
                text = text,
                safeEnd = safeEnd,
            )
        safeEnd =
            holdBackPartialMarkers(
                text = text,
                safeEnd = incompleteJson.safeEnd,
                incompleteJsonStart = incompleteJson.start,
            )
        return safeEnd
    }

    /** Holds back an unterminated `<system_context>` span and any split prefix of its markers. */
    private fun holdBackIncompleteSystemContext(
        text: String,
        safeEnd: Int,
    ): Int {
        var updated = safeEnd
        val systemContextOpen = text.lastIndexOf(AgentLoopWireKeys.SYSTEM_CONTEXT_PREFIX)
        if (systemContextOpen >= 0 && text.indexOf("</system_context>", systemContextOpen) < 0) {
            updated = minOf(updated, systemContextOpen)
        }
        partialPrefixAtEnd(text, AgentLoopWireKeys.SYSTEM_CONTEXT_PREFIX).takeIf { it > 0 }?.let { partial ->
            updated = minOf(updated, text.length - partial)
        }
        partialPrefixAtEnd(text, "<system_context").takeIf { it > 0 }?.let { partial ->
            updated = minOf(updated, text.length - partial)
        }
        return updated
    }

    /** Holds back an unterminated legacy `[Agent]` JSON block and any split marker prefix. */
    private fun holdBackLegacyAgentMarker(
        text: String,
        safeEnd: Int,
    ): Int {
        var updated = safeEnd
        val agentMarkerIndex = text.lastIndexOf(LEGACY_AGENT_MARKER)
        if (agentMarkerIndex >= 0) {
            updated =
                holdBackUnterminatedAgentJson(
                    text = text,
                    safeEnd = updated,
                    agentMarkerIndex = agentMarkerIndex,
                )
        }
        partialPrefixAtEnd(text, LEGACY_AGENT_MARKER).takeIf { it > 0 }?.let { partial ->
            updated = minOf(updated, text.length - partial)
        }
        return updated
    }

    /** Holds back from the `[Agent]` marker when its JSON object is absent or unterminated. */
    private fun holdBackUnterminatedAgentJson(
        text: String,
        safeEnd: Int,
        agentMarkerIndex: Int,
    ): Int {
        val afterMarker = skipWhitespace(text, agentMarkerIndex + LEGACY_AGENT_MARKER.length)
        return when {
            afterMarker < text.length && text[afterMarker] == '{' && findMatchingBraceEnd(text, afterMarker) < 0 ->
                minOf(safeEnd, agentMarkerIndex)

            afterMarker == text.length -> minOf(safeEnd, agentMarkerIndex)
            else -> safeEnd
        }
    }

    /** Locates an incomplete trailing JSON object, if any, and holds back to its start. */
    private fun findIncompleteJson(
        text: String,
        safeEnd: Int,
    ): IncompleteJson {
        val agentKeyMarker = "\"${AgentLoopWireKeys.ENGINE_PAYLOAD_JSON_KEY}\""
        val agentKeyIndex = text.lastIndexOf(agentKeyMarker)
        if (agentKeyIndex >= 0) {
            return incompleteJsonForAgentKey(
                text = text,
                safeEnd = safeEnd,
                agentKeyIndex = agentKeyIndex,
            )
        }
        val openBraceIndex = text.lastIndexOf('{')
        return if (openBraceIndex >= 0 && findMatchingBraceEnd(text, openBraceIndex) < 0) {
            IncompleteJson(start = openBraceIndex, safeEnd = minOf(safeEnd, openBraceIndex))
        } else {
            IncompleteJson(start = -1, safeEnd = safeEnd)
        }
    }
}
