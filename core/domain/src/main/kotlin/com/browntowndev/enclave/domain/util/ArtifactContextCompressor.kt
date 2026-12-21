package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Utility for compressing chat history during an incremental artifact generation loop.
 * It replaces bulky APPEND_BLOCKS tool results with a concise summary of progress
 * to stay within context window limits.
 */
object ArtifactContextCompressor {
    private val json = Json { ignoreUnknownKeys = true }

    private const val STATUS_KEY = "status"
    private const val STATUS_SUCCESS = "success"
    private const val TOTAL_BLOCKS_KEY = "totalBlocks"
    private const val MALFORMED_TOTAL_BLOCKS_REASON = "totalBlocks is not an integer"

    /** Totals captured from the most recent append_blocks result in the history. */
    private data class AppendLoopSummary(
        val totalBlocks: Int,
        val lastBlockText: String?,
    )

    private sealed interface LoopScan {
        data object NotFound : LoopScan

        data class Found(
            val summary: AppendLoopSummary,
        ) : LoopScan

        data class Malformed(
            val reason: String,
        ) : LoopScan
    }

    sealed interface ArtifactCompressionOutcome {
        /** Compression applied (or no artifact loop was present and history is unchanged). */
        data class Success(
            val messages: List<ChatMessage>,
        ) : ArtifactCompressionOutcome

        /**
         * A history payload matched the artifact-result pattern but its fields
         * could not be extracted. Callers keep the original history and record
         * the failure; [reason] is bounded and carries no payload content.
         */
        data class Malformed(
            val reason: String,
        ) : ArtifactCompressionOutcome
    }

    /**
     * Compresses the provided history by squashing consecutive APPEND_BLOCKS calls.
     * Retains the literal text of the very last block for continuity.
     *
     * History entries that are not JSON artifact results are ordinary chat
     * content and are skipped silently. A payload that matches the artifact
     * pattern (success status with a totalBlocks field) but cannot be
     * extracted yields [ArtifactCompressionOutcome.Malformed] instead.
     */
    fun compress(history: List<ChatMessage>): ArtifactCompressionOutcome =
        when (val scan = scanForAppendLoop(history)) {
            LoopScan.NotFound -> ArtifactCompressionOutcome.Success(history)
            is LoopScan.Malformed -> ArtifactCompressionOutcome.Malformed(scan.reason)
            is LoopScan.Found -> ArtifactCompressionOutcome.Success(buildCompressedHistory(history, scan.summary))
        }

    /**
     * Scans from the most recent message backwards for a successful append_blocks
     * tool result. Every matching payload is parsed, so a malformed older payload
     * fails the whole compression; only the most recent match contributes totals.
     */
    private fun scanForAppendLoop(history: List<ChatMessage>): LoopScan {
        var summary: AppendLoopSummary? = null
        var scan: LoopScan? = null
        var i = history.lastIndex
        while (i >= 0 && scan == null) {
            val message = history[i]
            val payload = if (message.role == Role.USER) parseArtifactResult(message.content) else null
            if (payload != null) {
                val totalBlocks = (payload[TOTAL_BLOCKS_KEY] as? JsonPrimitive)?.content?.toIntOrNull()
                if (totalBlocks == null) {
                    scan = LoopScan.Malformed(MALFORMED_TOTAL_BLOCKS_REASON)
                } else if (summary == null) {
                    summary = AppendLoopSummary(totalBlocks, extractLastBlockText(history, i))
                }
            }
            i--
        }
        return scan ?: summary?.let { LoopScan.Found(it) } ?: LoopScan.NotFound
    }

    /** Returns the payload when [content] is a successful result carrying a totalBlocks field. */
    private fun parseArtifactResult(content: String): JsonObject? {
        val payload =
            try {
                json.parseToJsonElement(content) as? JsonObject
            } catch (_: Exception) {
                // Not JSON: ordinary chat content, plain skip.
                null
            } ?: return null
        val status = (payload[STATUS_KEY] as? JsonPrimitive)?.content
        return payload.takeIf { status == STATUS_SUCCESS && payload.containsKey(TOTAL_BLOCKS_KEY) }
    }

    private fun extractLastBlockText(
        history: List<ChatMessage>,
        resultIndex: Int,
    ): String? {
        if (resultIndex == 0) return null
        val assistantMessage = history[resultIndex - 1]
        return if (assistantMessage.role == Role.ASSISTANT) {
            extractLastBlockTextFromAssistant(assistantMessage.content)
        } else {
            null
        }
    }

    /** Drops append-loop messages, inserting [summary] where each loop ends. */
    private fun buildCompressedHistory(
        history: List<ChatMessage>,
        summary: AppendLoopSummary,
    ): List<ChatMessage> {
        val compressed = mutableListOf<ChatMessage>()
        var inAppendLoop = false
        for (message in history) {
            if (isAppendBlocksMessage(message)) {
                inAppendLoop = true
                continue // Skip these messages
            }
            if (inAppendLoop) {
                // Loop ended, insert summary
                compressed.add(ChatMessage(Role.SYSTEM, buildSummary(summary)))
                inAppendLoop = false
            }
            compressed.add(message)
        }
        return compressed
    }

    private fun isAppendBlocksMessage(message: ChatMessage): Boolean {
        // Catch both the tool call and the success result
        return message.content.contains(ToolDefinition.APPEND_BLOCKS.name) ||
            (message.content.contains("\"$TOTAL_BLOCKS_KEY\"") && message.content.contains("\"$STATUS_SUCCESS\""))
    }

    private fun extractLastBlockTextFromAssistant(content: String): String? {
        return try {
            // This is complex because different providers format tool calls differently.
            // For now, we'll try a regex to find the blocks array and get the last text field.
            val blocksMatch = Regex("\"blocks\"\\s*:\\s*(\\[.*?\\])", RegexOption.DOT_MATCHES_ALL).find(content)
            val blocksJson = blocksMatch?.groupValues?.get(1) ?: return null
            val blocks = json.parseToJsonElement(blocksJson).jsonArray
            val lastBlock = blocks.lastOrNull()?.jsonObject ?: return null

            // Handle different block types (heading, paragraph, etc.)
            lastBlock["text"]?.jsonPrimitive?.content
                ?: lastBlock["items"]
                    ?.jsonArray
                    ?.lastOrNull()
                    ?.jsonPrimitive
                    ?.content
                ?: lastBlock["latex"]?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        }
    }

    private fun buildSummary(summary: AppendLoopSummary): String =
        buildString {
            append("System Note: Previous document blocks have been saved to the local artifact database. ")
            append("You have generated ${summary.totalBlocks} blocks so far. ")
            if (summary.lastBlockText != null) {
                append("The literal text of your last generated block was: \"${summary.lastBlockText}\". ")
                append("CONTINUE your generation seamlessly from this exact point, starting with the very next logical block. ")
            } else {
                append("Continue your generation from where you left off. ")
            }
            append("Do not repeat any previously generated content.")
        }
}
