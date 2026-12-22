package com.browntowndev.enclave.domain.model.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

class UtilityTypeTest {
    @Test
    fun `displayName returns user-friendly labels`() {
        assertEquals("Speech Recognition", UtilityType.WHISPER.displayName())
        assertEquals("Embeddings", UtilityType.ONNX_MODEL.displayName())
        assertEquals("Embedding Vocabulary", UtilityType.ONNX_VOCAB.displayName())
        assertEquals("Utility Model", UtilityType.ONNX.displayName())
    }

    // Characterization: fromApiValue has always returned null for unknown
    // values (never thrown), which is what lets callers skip retired utility
    // types instead of failing the whole catalog parse.
    @Test
    @Tag("characterization")
    fun `fromApiValue returns null for unknown values instead of throwing`() {
        assertNull(UtilityType.fromApiValue(null))
        assertNull(UtilityType.fromApiValue(""))
        assertNull(UtilityType.fromApiValue("bogus_utility_type"))
        assertEquals(UtilityType.WHISPER, UtilityType.fromApiValue("whisper"))
        assertEquals(UtilityType.WHISPER, UtilityType.fromApiValue("WHISPER"))
        assertEquals(UtilityType.WHISPER, UtilityType.fromApiValue("Whisper"))
    }
}
