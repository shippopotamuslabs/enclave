package com.browntowndev.enclave.core.infrastructure.data.tokenizer

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Characterization pins for [KotlinWordPieceTokenizer] (ENC-929/ENC-940): the
 * tokenizer had no direct tests, so these record its current WordPiece
 * behavior — CLS/SEP placement, padding, greedy longest-match subwords, the
 * single UNK for an unmatched remainder, and truncation to `maxLength - 2`
 * tokens.
 *
 * Vocab ids follow line order: [PAD]=0, [UNK]=1, [CLS]=2, [SEP]=3, hello=4,
 * world=5, ##s=6, test=7, ##ing=8.
 */
@Tag("characterization")
class KotlinWordPieceTokenizerTest {
    @TempDir
    lateinit var tempDir: File

    private fun tokenizer(): KotlinWordPieceTokenizer {
        val vocabFile = File(tempDir, "vocab.txt")
        vocabFile.writeText("[PAD]\n[UNK]\n[CLS]\n[SEP]\nhello\nworld\n##s\ntest\n##ing\n")
        return KotlinWordPieceTokenizer(vocabFile)
    }

    @Test
    fun `tokenize wraps known words with CLS and SEP and pads the rest`() {
        val result = tokenizer().tokenize("hello world", maxLength = 8)

        assertArrayEquals(longArrayOf(2, 4, 5, 3, 0, 0, 0, 0), result.inputIds)
        assertArrayEquals(longArrayOf(1, 1, 1, 1, 0, 0, 0, 0), result.attentionMask)
        assertArrayEquals(LongArray(8), result.tokenTypeIds)
    }

    @Test
    fun `tokenize splits a word into greedy longest-match subwords`() {
        val result = tokenizer().tokenize("tests", maxLength = 8)

        assertArrayEquals(longArrayOf(2, 7, 6, 3, 0, 0, 0, 0), result.inputIds)
    }

    @Test
    fun `tokenize emits one UNK and stops the word at an unmatched remainder`() {
        val result = tokenizer().tokenize("helloz", maxLength = 8)

        assertArrayEquals(longArrayOf(2, 4, 1, 3, 0, 0, 0, 0), result.inputIds)
    }

    @Test
    fun `tokenize emits UNK for a wholly unknown word`() {
        val result = tokenizer().tokenize("hello xyz", maxLength = 8)

        assertArrayEquals(longArrayOf(2, 4, 1, 3, 0, 0, 0, 0), result.inputIds)
    }

    @Test
    fun `tokenize truncates tokens to maxLength minus CLS and SEP`() {
        val result = tokenizer().tokenize("hello world hello world hello", maxLength = 4)

        assertArrayEquals(longArrayOf(2, 4, 5, 3), result.inputIds)
        assertArrayEquals(longArrayOf(1, 1, 1, 1), result.attentionMask)
    }

    @Test
    fun `known word emits cls word sep with attention mask`() {
        val result = tokenizer().tokenize(text = "hello", maxLength = 8)

        assertEquals(2L, result.inputIds[0])
        assertEquals(4L, result.inputIds[1])
        assertEquals(3L, result.inputIds[2])
        assertEquals(0L, result.inputIds[3])
        assertEquals(1L, result.attentionMask[0])
        assertEquals(1L, result.attentionMask[1])
        assertEquals(1L, result.attentionMask[2])
        assertEquals(0L, result.attentionMask[3])
        assertEquals(0L, result.tokenTypeIds[0])
    }

    @Test
    fun `unknown word emits unk token`() {
        val result = tokenizer().tokenize(text = "zzz", maxLength = 8)

        assertEquals(2L, result.inputIds[0])
        assertEquals(1L, result.inputIds[1])
        assertEquals(3L, result.inputIds[2])
    }

    @Test
    fun `continuation subword uses hash prefix`() {
        val result = tokenizer().tokenize(text = "helloing", maxLength = 8)

        assertEquals(2L, result.inputIds[0])
        assertEquals(4L, result.inputIds[1])
        assertEquals(8L, result.inputIds[2])
        assertEquals(3L, result.inputIds[3])
    }
}
