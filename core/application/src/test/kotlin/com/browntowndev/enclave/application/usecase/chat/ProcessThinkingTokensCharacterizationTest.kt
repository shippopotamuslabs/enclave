package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase.EmittedSegment
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase.SegmentKind
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase.ThinkingState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization tests pinning the current behavior of [ProcessThinkingTokensUseCase]
 * before its whole-buffer scan is simplified to a state-driven scan. Expectations
 * describe today's behavior, including redundant opposite-family tokens (a stray end
 * token while visible, a nested start token while thinking) being dropped without
 * changing state.
 */
@Tag("characterization")
class ProcessThinkingTokensCharacterizationTest {
    private lateinit var useCase: ProcessThinkingTokensUseCase

    @BeforeEach
    fun setup() {
        useCase = ProcessThinkingTokensUseCase()
    }

    @Test
    fun `angle blocks emit exact segment sequence for text before between and after`() {
        val state = useCase("", "A<think>B</think>C<think>D</think>E", false)
        assertEquals(listOf(visible("A"), thinking("B"), visible("C"), thinking("D"), visible("E")), state.emittedSegments)
        assertEquals("BD", state.accumulatedThinkingText)
        assertEquals("ACE", state.accumulatedVisibleText)
        assertEquals(false, state.isThinking)
        assertEquals("", state.buffer)
    }

    @Test
    fun `bracket blocks emit exact segment sequence`() {
        val state = useCase("", "A[THINK]B[/THINK]C", false)
        assertEquals(listOf(visible("A"), thinking("B"), visible("C")), state.emittedSegments)
        assertEquals(false, state.isThinking)
        assertEquals("", state.buffer)
    }

    @Test
    fun `mixed token families pair across angle and bracket`() {
        val state = useCase("", "<think>A[/THINK]B[THINK]C</think>D", false)
        assertEquals(listOf(thinking("A"), visible("B"), thinking("C"), visible("D")), state.emittedSegments)
        assertEquals("AC", state.accumulatedThinkingText)
        assertEquals("BD", state.accumulatedVisibleText)
    }

    @Test
    fun `unterminated think at stream end stays thinking with empty buffer`() {
        val state = useCase("", "A<think>reasoning", false)
        assertEquals(listOf(visible("A"), thinking("reasoning")), state.emittedSegments)
        assertEquals(true, state.isThinking)
        assertEquals("", state.buffer)
    }

    @Test
    fun `unterminated think holds partial end token in buffer`() {
        val state = useCase("", "<think>reasoning</thi", false)
        assertEquals(listOf(thinking("reasoning")), state.emittedSegments)
        assertEquals(true, state.isThinking)
        assertEquals("</thi", state.buffer)
    }

    @Test
    fun `partial start token at buffer end is held while visible`() {
        val state = useCase("", "Hello <thi", false)
        assertEquals(listOf(visible("Hello ")), state.emittedSegments)
        assertEquals("<thi", state.buffer)
        assertEquals(false, state.isThinking)
    }

    @Test
    fun `held partial token that resolves to plain text is emitted as text`() {
        val state1 = useCase("", "<th", false)
        assertTrue(state1.emittedSegments.isEmpty())
        assertEquals("<th", state1.buffer)
        val state2 = advance(state1, "inx>rest")
        assertEquals(listOf(visible("<thinx>rest")), state2.emittedSegments)
        assertEquals("", state2.buffer)
        assertEquals(false, state2.isThinking)
    }

    @Test
    fun `start token split across chunks holds partial then transitions`() {
        val state1 = useCase("", "Hello <thi", false)
        assertEquals("<thi", state1.buffer)
        assertEquals(listOf(visible("Hello ")), state1.emittedSegments)
        val state2 = advance(state1, "nk>reasoning</think> world")
        assertEquals(listOf(thinking("reasoning"), visible(" world")), state2.emittedSegments)
        assertEquals("Hello  world", state2.accumulatedVisibleText)
        assertEquals("reasoning", state2.accumulatedThinkingText)
        assertEquals(false, state2.isThinking)
        assertEquals("", state2.buffer)
    }

    @Test
    fun `end token split across chunks holds partial then transitions`() {
        val state1 = useCase("", "<think>reasoning</th", false)
        assertEquals("</th", state1.buffer)
        assertEquals(true, state1.isThinking)
        assertEquals(listOf(thinking("reasoning")), state1.emittedSegments)
        val state2 = advance(state1, "ink> world")
        assertEquals(listOf(visible(" world")), state2.emittedSegments)
        assertEquals(false, state2.isThinking)
        assertEquals("", state2.buffer)
    }

    @Test
    fun `bracket start token split across chunks transitions`() {
        val chunks = listOf("A[TH", "INK]B[/THINK]C")
        assertEquals(listOf(visible("A"), thinking("B"), visible("C")), segmentsOf(chunks))
        assertEquals("", finalState(chunks).buffer)
        assertEquals(false, finalState(chunks).isThinking)
    }

    @Test
    fun `bracket end token split across chunks transitions`() {
        val chunks = listOf("[THINK]B[/TH", "INK]C")
        assertEquals(listOf(thinking("B"), visible("C")), segmentsOf(chunks))
    }

    @Test
    fun `tokens split at several points across many chunks resolve identically`() {
        val chunks = listOf("Hello <th", "ink>rea", "soning</thi", "nk> world")
        assertEquals(listOf(visible("Hello "), thinking("reasoning"), visible(" world")), segmentsOf(chunks))
        val state = finalState(chunks)
        assertEquals("reasoning", state.accumulatedThinkingText)
        assertEquals("Hello  world", state.accumulatedVisibleText)
        assertEquals("", state.buffer)
        assertEquals(false, state.isThinking)
    }

    @Test
    fun `adjacent empty angle block emits nothing`() {
        val state = useCase("", "<think></think>", false)
        assertTrue(state.emittedSegments.isEmpty())
        assertEquals("", state.accumulatedThinkingText)
        assertEquals("", state.accumulatedVisibleText)
        assertEquals(false, state.isThinking)
        assertEquals("", state.buffer)
    }

    @Test
    fun `adjacent nested bracket tokens inside angle block are dropped`() {
        val state = useCase("", "<think>[THINK]a[/THINK]</think>", false)
        assertEquals(listOf(thinking("a")), state.emittedSegments)
        assertEquals("a", state.accumulatedThinkingText)
        assertEquals("", state.accumulatedVisibleText)
        assertEquals(false, state.isThinking)
    }

    @Test
    fun `empty chunk on fresh state emits nothing`() {
        val state = useCase("", "", false)
        assertTrue(state.emittedSegments.isEmpty())
        assertEquals("", state.buffer)
        assertEquals(false, state.isThinking)
        assertEquals("", state.accumulatedThinkingText)
        assertEquals("", state.accumulatedVisibleText)
    }

    @Test
    fun `empty chunk preserves held partial token`() {
        val state = useCase("<thi", "", false)
        assertTrue(state.emittedSegments.isEmpty())
        assertEquals("<thi", state.buffer)
        assertEquals(false, state.isThinking)
    }

    @Test
    fun `empty chunk in middle of a stream does not change the outcome`() {
        val chunks = listOf("<thi", "", "nk>x</think>y")
        assertEquals(listOf(thinking("x"), visible("y")), segmentsOf(chunks))
        assertEquals("", finalState(chunks).buffer)
    }

    @Test
    fun `stray end token while visible is dropped not emitted`() {
        val state = useCase("", "A</think>B", false)
        assertEquals(listOf(visible("AB")), state.emittedSegments)
        assertEquals("AB", state.accumulatedVisibleText)
        assertEquals("", state.accumulatedThinkingText)
        assertEquals(false, state.isThinking)
        assertEquals("", state.buffer)
    }

    @Test
    fun `stray end token split across chunks while visible is dropped`() {
        val state1 = useCase("", "A</thi", false)
        assertEquals("</thi", state1.buffer)
        assertEquals(listOf(visible("A")), state1.emittedSegments)
        assertEquals(listOf(visible("AB")), segmentsOf(listOf("A</thi", "nk>B")))
    }

    @Test
    fun `nested start token while thinking is dropped not emitted`() {
        val state = useCase("", "<think>a<think>b</think>c", false)
        assertEquals(listOf(thinking("ab"), visible("c")), state.emittedSegments)
        assertEquals("ab", state.accumulatedThinkingText)
        assertEquals(false, state.isThinking)
    }

    @Test
    fun `nested start token split across chunks while thinking is held then dropped`() {
        val state1 = useCase("", "<think>a<thi", false)
        assertEquals("<thi", state1.buffer)
        assertEquals(true, state1.isThinking)
        assertEquals(listOf(thinking("a")), state1.emittedSegments)
        assertEquals(listOf(thinking("ab"), visible("c")), segmentsOf(listOf("<think>a<thi", "nk>b</think>c")))
    }

    @Test
    fun `second end token after a closed block is dropped while visible`() {
        val state = useCase("", "<think>A</think>A</think>\nText", false)
        assertEquals(listOf(thinking("A"), visible("A\nText")), state.emittedSegments)
        assertEquals("A\nText", state.accumulatedVisibleText)
    }

    @Test
    fun `whitespace around block transitions is preserved without trimming`() {
        val state = useCase("", "<think>\n  thought \n</think>\n answer ", false)
        assertEquals(listOf(thinking("\n  thought \n"), visible("\n answer ")), state.emittedSegments)
    }

    @Test
    fun `visible text before a trailing start token is emitted and state flips`() {
        val state = useCase("", "hello<think>", false)
        assertEquals(listOf(visible("hello")), state.emittedSegments)
        assertEquals(true, state.isThinking)
        assertEquals("", state.buffer)
    }

    @Test
    fun `chunking invariance - every two-chunk split and char-by-char match single chunk`() {
        val texts =
            listOf(
                "Hello <think>reasoning</think> world",
                "A[THINK]B[/THINK]C<think>D</think>E",
                "A</think>B<think>C<think>D[/THINK]E",
            )
        for (text in texts) {
            val expected = useCase("", text, false)
            val chunkings =
                (0..text.length).map { split -> listOf(text.substring(0, split), text.substring(split)) } +
                    listOf(text.map { it.toString() })
            for (chunks in chunkings) {
                val label = "chunks=$chunks text='$text'"
                assertEquals(expected.emittedSegments, segmentsOf(chunks), label)
                val result = finalState(chunks)
                assertEquals(expected.buffer, result.buffer, label)
                assertEquals(expected.isThinking, result.isThinking, label)
                assertEquals(expected.accumulatedThinkingText, result.accumulatedThinkingText, label)
                assertEquals(expected.accumulatedVisibleText, result.accumulatedVisibleText, label)
            }
        }
    }

    private fun visible(text: String): EmittedSegment = EmittedSegment(kind = SegmentKind.VISIBLE, text = text)

    private fun thinking(text: String): EmittedSegment = EmittedSegment(kind = SegmentKind.THINKING, text = text)

    private fun advance(state: ThinkingState, chunk: String): ThinkingState =
        useCase(state.buffer, chunk, state.isThinking, state.accumulatedThinkingText, state.accumulatedVisibleText)

    private fun finalState(chunks: List<String>): ThinkingState =
        chunks.fold(useCase("", "", false)) { state, chunk -> advance(state, chunk) }

    private fun segmentsOf(chunks: List<String>): List<EmittedSegment> {
        var state = useCase("", "", false)
        val segments = mutableListOf<EmittedSegment>()
        for (chunk in chunks) {
            state = advance(state, chunk)
            segments += state.emittedSegments
        }
        return mergeAdjacent(segments)
    }

    private fun mergeAdjacent(segments: List<EmittedSegment>): List<EmittedSegment> {
        val merged = mutableListOf<EmittedSegment>()
        for (segment in segments) {
            val last = merged.lastOrNull()
            if (last != null && last.kind == segment.kind) {
                merged[merged.lastIndex] = last.copy(text = last.text + segment.text)
            } else {
                merged += segment
            }
        }
        return merged
    }
}

