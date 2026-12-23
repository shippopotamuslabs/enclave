package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.domain.model.inference.AgentLoopWireKeys

internal const val LEGACY_AGENT_MARKER = "[Agent]"

/** Incomplete-JSON scan result: its start index (-1 when none) and the held-back safe end. */
internal data class IncompleteJson(
    val start: Int,
    val safeEnd: Int,
)

/** Incomplete-JSON scan for the engine-payload key: holds back to the key or its object start. */
internal fun incompleteJsonForAgentKey(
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
internal fun holdBackPartialMarkers(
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

internal fun partialPrefixAtEnd(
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

internal fun stripLegacyAgentBlocks(text: String): String {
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

internal fun stripAgentJsonBlocks(text: String): String {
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

internal fun skipWhitespace(
    text: String,
    startIndex: Int,
): Int {
    var cursor = startIndex
    while (cursor < text.length && text[cursor].isWhitespace()) {
        cursor++
    }
    return cursor
}

internal fun findMatchingBraceEnd(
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
internal class BraceScan {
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
