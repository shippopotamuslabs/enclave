package com.browntowndev.enclave.application.usecase.chat

import javax.inject.Inject
import kotlin.math.max

/**
 * Streaming parser for mixed visible assistant text and hidden thinking text.
 *
 * Supports:
 * 1) Interleaved visible text + <think>...</think> blocks (and other token types like [THINK])
 * 2) Standard "all thinking first, then answer" flows
 * 3) Tokens split across chunk boundaries
 *
 * Redundant opposite-family tokens are dropped without state change.
 *
 * Example:
 * "Hello <thi" + "nk>reasoning</th" + "ink> world"
 *
 * Output:
 * VISIBLE("Hello ")
 * THINKING("reasoning")
 * VISIBLE(" world")
 */
open class ProcessThinkingTokensUseCase
    @Inject
    constructor() {
        companion object {
            private val START_TOKENS = listOf("<think>", "[THINK]")
            private val END_TOKENS = listOf("</think>", "[/THINK]")
            private val ALL_TOKENS = START_TOKENS + END_TOKENS
        }

        /**
         * Processes a newly arrived chunk.
         *
         * @param currentBuffer leftover partial-token buffer from the previous call
         * @param newChunk new streamed text chunk
         * @param isThinking whether parser is currently inside a <think> block
         * @param accumulatedThinkingText cumulative thinking text from previous calls (for streaming)
         * @param accumulatedVisibleText cumulative visible text from previous calls (for streaming)
         *
         * @return updated parser state plus typed emitted segments with cumulative text
         */
        open operator fun invoke(
            currentBuffer: String,
            newChunk: String,
            isThinking: Boolean,
            accumulatedThinkingText: String = "",
            accumulatedVisibleText: String = "",
        ): ThinkingState {
            var buffer = currentBuffer + newChunk
            var thinking = isThinking
            val emitted = mutableListOf<EmittedSegment>()

            while (buffer.isNotEmpty()) {
                // Earliest token wins. Assigning state from the matched token makes
                // opposite-family tokens no-ops (dropped without state change).
                val match = earliestToken(buffer, ALL_TOKENS)
                if (match != null) {
                    val (newThinking, newBuffer) =
                        consumeToken(match = match, buffer = buffer, thinking = thinking, emitted = emitted)
                    thinking = newThinking
                    buffer = newBuffer
                } else {
                    val newBuffer = consumePlainText(buffer = buffer, thinking = thinking, emitted = emitted)
                    // Entire buffer could still become a token prefix, so hold it.
                    if (newBuffer == null) break
                    buffer = newBuffer
                }
            }

            val merged = emitted.mergeAdjacent()

            // Build new accumulated values from emitted segments
            val newAccumulatedThinking =
                accumulatedThinkingText +
                    merged
                        .asSequence()
                        .filter { it.kind == SegmentKind.THINKING }
                        .joinToString("") { it.text }
            val newAccumulatedVisible =
                accumulatedVisibleText +
                    merged
                        .asSequence()
                        .filter { it.kind == SegmentKind.VISIBLE }
                        .joinToString("") { it.text }

            return ThinkingState(
                isThinking = thinking,
                buffer = buffer,
                emittedSegments = merged,
                accumulatedThinkingText = newAccumulatedThinking,
                accumulatedVisibleText = newAccumulatedVisible,
            )
        }

        private fun consumeToken(
            match: Pair<Int, String>,
            buffer: String,
            thinking: Boolean,
            emitted: MutableList<EmittedSegment>,
        ): Pair<Boolean, String> {
            if (match.first > 0) {
                val kind = if (thinking) SegmentKind.THINKING else SegmentKind.VISIBLE
                emitted += EmittedSegment(kind = kind, text = buffer.substring(0, match.first))
            }
            val newThinking = match.second in START_TOKENS
            return newThinking to buffer.substring(match.first + match.second.length)
        }

        private fun consumePlainText(
            buffer: String,
            thinking: Boolean,
            emitted: MutableList<EmittedSegment>,
        ): String? {
            val suffixToKeep = longestPossibleTokenPrefixSuffix(buffer)
            val safeEmitLength = buffer.length - suffixToKeep.length
            if (safeEmitLength <= 0) return null
            val kind = if (thinking) SegmentKind.THINKING else SegmentKind.VISIBLE
            emitted += EmittedSegment(kind = kind, text = buffer.substring(0, safeEmitLength))
            return buffer.substring(safeEmitLength)
        }

        private fun earliestToken(text: String, tokens: List<String>): Pair<Int, String>? {
            var bestIndex = -1
            var bestToken = ""
            for (token in tokens) {
                val index = text.indexOf(token)
                if (index >= 0 && (bestIndex == -1 || index < bestIndex)) {
                    bestIndex = index
                    bestToken = token
                }
            }
            return if (bestIndex >= 0) bestIndex to bestToken else null
        }

        /**
         * Finds the longest suffix of [text] that could be the prefix of either token.
         *
         * Examples:
         * - "abc<th"     -> "<th"
         * - "xyz</thi"   -> "</thi"
         * - "hello"      -> ""
         */
        private fun longestPossibleTokenPrefixSuffix(text: String): String {
            val maxTokenLength = ALL_TOKENS.maxOf { it.length }
            val start = max(0, text.length - maxTokenLength + 1)

            for (i in start until text.length) {
                val suffix = text.substring(i)
                if (ALL_TOKENS.any { token -> token.startsWith(suffix) }) {
                    return suffix
                }
            }
            return ""
        }

        /**
         * Merge consecutive segments of the same kind to reduce noisy downstream handling.
         */
        private fun List<EmittedSegment>.mergeAdjacent(): List<EmittedSegment> {
            if (isEmpty()) return emptyList()

            val merged = mutableListOf<EmittedSegment>()
            var current = first()

            for (i in 1 until size) {
                val next = this[i]
                current =
                    if (current.kind == next.kind) {
                        current.copy(text = current.text + next.text)
                    } else {
                        merged += current
                        next
                    }
            }

            merged += current
            return merged
        }

        data class ThinkingState(
            val isThinking: Boolean,
            val buffer: String,
            val emittedSegments: List<EmittedSegment>,
            // Cumulative tracking for streaming across multiple calls
            val accumulatedThinkingText: String = "",
            val accumulatedVisibleText: String = "",
        ) {
            /**
             * Convenience accessors if the caller wants split channels.
             * Returns cumulative text including content from previous calls.
             */
            val visibleTextToEmit: String
                get() = accumulatedVisibleText

            val thinkingTextToEmit: String
                get() = accumulatedThinkingText

            /**
             * Kept for easier migration, but ambiguous for mixed-mode output.
             * Prefer visibleTextToEmit / thinkingTextToEmit / emittedSegments.
             */
            val textToEmit: String
                get() = emittedSegments.joinToString(separator = "") { it.text }
        }

        data class EmittedSegment(
            val kind: SegmentKind,
            val text: String,
        )

        enum class SegmentKind {
            VISIBLE,
            THINKING,
        }
    }
