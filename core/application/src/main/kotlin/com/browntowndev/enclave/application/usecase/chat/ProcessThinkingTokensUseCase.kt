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
                // Search only the token family that flips state from here: start tokens
                // while visible, end tokens while thinking. Opposite-family tokens never
                // flip state and were dropped by the previous scan (stray end token while
                // visible, nested start token while thinking), so they are removed from
                // the text emitted in the current state instead of being emitted as text.
                val transitionTokens = if (thinking) END_TOKENS else START_TOKENS
                val droppedTokens = if (thinking) START_TOKENS else END_TOKENS
                val kind = if (thinking) SegmentKind.THINKING else SegmentKind.VISIBLE
                val transition = earliestToken(buffer, transitionTokens)

                if (transition != null) {
                    if (transition.first > 0) {
                        val text = removeTokens(buffer.substring(0, transition.first), droppedTokens)
                        if (text.isNotEmpty()) {
                            emitted += EmittedSegment(kind = kind, text = text)
                        }
                    }
                    thinking = !thinking
                    buffer = buffer.substring(transition.first + transition.second.length)
                } else {
                    val dropped = earliestToken(buffer, droppedTokens)
                    if (dropped != null) {
                        if (dropped.first > 0) {
                            emitted += EmittedSegment(kind = kind, text = buffer.substring(0, dropped.first))
                        }
                        buffer = buffer.substring(dropped.first + dropped.second.length)
                    } else {
                        val suffixToKeep = longestPossibleTokenPrefixSuffix(buffer)

                        val safeEmitLength = buffer.length - suffixToKeep.length
                        if (safeEmitLength > 0) {
                            emitted += EmittedSegment(kind = kind, text = buffer.substring(0, safeEmitLength))
                            buffer = buffer.substring(safeEmitLength)
                        } else {
                            // Entire buffer could still become a token prefix, so hold it.
                            break
                        }
                    }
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
         * Removes every complete occurrence of [tokens] from [text] in one left-to-right
         * pass. Characters joined by a removed token are kept as plain text and are not
         * rescanned, matching the previous scan's forward-only processing.
         */
        private fun removeTokens(text: String, tokens: List<String>): String {
            val kept = StringBuilder(text.length)
            var index = 0
            while (index < text.length) {
                val token =
                    if (text[index] == '<' || text[index] == '[') {
                        tokens.firstOrNull { text.startsWith(it, index) }
                    } else {
                        null
                    }
                if (token != null) {
                    index += token.length
                } else {
                    kept.append(text[index])
                    index++
                }
            }
            return kept.toString()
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
