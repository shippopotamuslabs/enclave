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

    private const val LEGACY_AGENT_MARKER = "[Agent]"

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

    /** Incomplete-JSON scan result: its start index (-1 when none) and the held-back safe end. */
    private data class IncompleteJson(
        val start: Int,
        val safeEnd: Int,
    )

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

    /** Incomplete-JSON scan for the engine-payload key: holds back to the key or its object start. */
    private fun incompleteJsonForAgentKey(
        text: String,
        safeEnd: Int,
        agentKeyIndex: Int,
    ): IncompleteJson {
        val objectStart = text.lastIndexOf('{', agentKeyIndex)
        if (objectStart < 0) {
            return IncompleteJson(start = -1, safeEnd = minOf(safeEnd, agentKeyIndex))
        }
        return if (findMatchingBraceEnd(text, objectStart) < 0) {
            IncompleteJson(start = objectStart, safeEnd = minOf(safeEnd, objectStart))
        } else {
            IncompleteJson(start = -1, safeEnd = safeEnd)
        }
    }

    /** Holds back split prefixes of the agent-key marker / `{` only when no JSON block is incomplete. */
    private fun holdBackPartialMarkers(
        text: String,
        safeEnd: Int,
        incompleteJsonStart: Int,
    ): Int {
        if (incompleteJsonStart >= 0) {
            return safeEnd
        }
        var updated = safeEnd
        val agentKeyMarker = "\"${AgentLoopWireKeys.ENGINE_PAYLOAD_JSON_KEY}\""
        partialPrefixAtEnd(text, agentKeyMarker).takeIf { it > 0 }?.let { partial ->
            updated = minOf(updated, text.length - partial)
        }
        partialPrefixAtEnd(text, "{").takeIf { it > 0 }?.let { partial ->
            updated = minOf(updated, text.length - partial)
        }
        return updated
    }

    private fun partialPrefixAtEnd(
        text: String,
        marker: String,
    ): Int {
        for (length in marker.length - 1 downTo 1) {
            if (text.endsWith(marker.substring(0, length))) {
                return length
            }
        }
        return 0
    }

    private fun stripLegacyAgentBlocks(text: String): String {
        val builder = StringBuilder()
        var index = 0
        while (index < text.length) {
            val markerIndex = text.indexOf(LEGACY_AGENT_MARKER, index)
            if (markerIndex < 0) {
                builder.append(text.substring(index))
                return builder.toString()
            }
            builder.append(text.substring(index, markerIndex))
            val afterMarker = markerIndex + LEGACY_AGENT_MARKER.length
            val jsonStart = skipWhitespace(text, afterMarker)
            val objectEnd =
                if (jsonStart < text.length && text[jsonStart] == '{') {
                    findMatchingBraceEnd(text, jsonStart)
                } else {
                    -1
                }
            index =
                if (objectEnd >= 0) {
                    objectEnd + 1
                } else {
                    builder.append(LEGACY_AGENT_MARKER)
                    afterMarker
                }
        }
        return builder.toString()
    }

    private fun stripAgentJsonBlocks(text: String): String {
        val marker = "\"${AgentLoopWireKeys.ENGINE_PAYLOAD_JSON_KEY}\""
        val builder = StringBuilder()
        var index = 0
        while (index < text.length) {
            val start = text.indexOf(marker, index)
            if (start < 0) {
                builder.append(text.substring(index))
                return builder.toString()
            }
            val objectStart = text.lastIndexOf('{', start)
            if (objectStart < index) {
                val nextIndex = start + marker.length
                builder.append(text.substring(index, nextIndex))
                index = nextIndex
            } else {
                val objectEnd = findMatchingBraceEnd(text, objectStart)
                if (objectEnd < 0) {
                    builder.append(text.substring(index))
                    return builder.toString()
                }
                builder.append(text.substring(index, objectStart))
                index = objectEnd + 1
            }
        }
        return builder.toString()
    }

    private fun skipWhitespace(
        text: String,
        startIndex: Int,
    ): Int {
        var cursor = startIndex
        while (cursor < text.length && text[cursor].isWhitespace()) {
            cursor++
        }
        return cursor
    }

    private fun findMatchingBraceEnd(
        text: String,
        openIndex: Int,
    ): Int {
        if (openIndex < 0 || openIndex >= text.length || text[openIndex] != '{') {
            return -1
        }
        val scan = BraceScan()
        for (index in openIndex until text.length) {
            if (scan.advance(text[index])) {
                return index
            }
        }
        return -1
    }

    /** Mutable brace-matching state: nesting depth plus JSON string/escape tracking. */
    private class BraceScan {
        private var depth = 0
        private var inString = false
        private var escaped = false

        /** Advances by one character; returns true when it closes the opening brace. */
        fun advance(char: Char): Boolean =
            if (inString) {
                advanceInString(char)
            } else {
                advanceOutsideString(char)
            }

        private fun advanceInString(char: Char): Boolean =
            when {
                escaped -> {
                    escaped = false
                    false
                }

                char == '\\' -> {
                    escaped = true
                    false
                }

                char == '"' -> {
                    inString = false
                    false
                }

                else -> false
            }

        private fun advanceOutsideString(char: Char): Boolean =
            when (char) {
                '"' -> {
                    inString = true
                    false
                }

                '{' -> {
                    depth++
                    false
                }

                '}' -> {
                    depth--
                    depth == 0
                }

                else -> false
            }
    }
}
