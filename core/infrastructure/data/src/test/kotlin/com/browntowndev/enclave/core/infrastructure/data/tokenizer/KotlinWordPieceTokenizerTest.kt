package com.browntowndev.enclave.core.infrastructure.data.tokenizer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

@Tag("characterization")
class KotlinWordPieceTokenizerTest {
    private fun newTokenizer(): KotlinWordPieceTokenizer {
        val vocabFile: File =
            Files
                .createTempFile("wordpiece-vocab", ".txt")
                .toFile()
        vocabFile.deleteOnExit()
        vocabFile.writeText(
            listOf(
                "[PAD]",
                "[UNK]",
                "[CLS]",
                "[SEP]",
                "hello",
                "world",
                "##ing",
            ).joinToString("\n"),
        )
        return KotlinWordPieceTokenizer(vocabFile)
    }

    @Test
    fun `known word emits cls word sep with attention mask`() {
        val result = newTokenizer().tokenize(text = "hello", maxLength = 8)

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
        val result = newTokenizer().tokenize(text = "zzz", maxLength = 8)

        assertEquals(2L, result.inputIds[0])
        assertEquals(1L, result.inputIds[1])
        assertEquals(3L, result.inputIds[2])
    }

    @Test
    fun `continuation subword uses hash prefix`() {
        val result = newTokenizer().tokenize(text = "helloing", maxLength = 8)

        assertEquals(2L, result.inputIds[0])
        assertEquals(4L, result.inputIds[1])
        assertEquals(6L, result.inputIds[2])
        assertEquals(3L, result.inputIds[3])
    }

    @Test
    fun `tokens are truncated to max length minus special tokens`() {
        val result = newTokenizer().tokenize(text = "hello world hello world hello", maxLength = 4)

        assertEquals(2L, result.inputIds[0])
        assertEquals(4L, result.inputIds[1])
        assertEquals(5L, result.inputIds[2])
        assertEquals(3L, result.inputIds[3])
        assertEquals(1L, result.attentionMask[3])
    }
}
