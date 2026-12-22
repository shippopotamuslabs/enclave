package com.browntowndev.enclave.domain.model.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ModelFileNameTest {
    @Test
    fun `model file name accepts a single-segment name`() {
        assertEquals("model.bin", ModelFileName("model.bin").raw)
    }

    @Test
    fun `model file name rejects a forward-slash path`() {
        assertThrows(IllegalArgumentException::class.java) { ModelFileName("a/b.bin") }
    }

    @Test
    fun `model file name rejects a backslash path`() {
        assertThrows(IllegalArgumentException::class.java) { ModelFileName("a\\b.bin") }
    }

    @Test
    fun `model file name rejects parent and current directory components`() {
        assertThrows(IllegalArgumentException::class.java) { ModelFileName("..") }
        assertThrows(IllegalArgumentException::class.java) { ModelFileName(".") }
    }

    @Test
    fun `model file name rejects blank`() {
        assertThrows(IllegalArgumentException::class.java) { ModelFileName("") }
        assertThrows(IllegalArgumentException::class.java) { ModelFileName(" ") }
    }

    @Test
    fun `downloaded model path accepts an absolute path`() {
        assertEquals("/abs/path", DownloadedModelPath("/abs/path").raw)
    }

    @Test
    fun `downloaded model path rejects a relative path and blank`() {
        assertThrows(IllegalArgumentException::class.java) { DownloadedModelPath("relative/path") }
        assertThrows(IllegalArgumentException::class.java) { DownloadedModelPath("") }
    }

    @Test
    fun `external files dir accepts an absolute path`() {
        assertEquals("/abs/path", ExternalFilesDir("/abs/path").raw)
    }

    @Test
    fun `external files dir rejects a relative path and blank`() {
        assertThrows(IllegalArgumentException::class.java) { ExternalFilesDir("relative/path") }
        assertThrows(IllegalArgumentException::class.java) { ExternalFilesDir("") }
    }

    @Test
    fun `model download dir accepts an absolute path`() {
        assertEquals("/abs/path", ModelDownloadDir("/abs/path").raw)
    }

    @Test
    fun `model download dir rejects a relative path and blank`() {
        assertThrows(IllegalArgumentException::class.java) { ModelDownloadDir("relative/path") }
        assertThrows(IllegalArgumentException::class.java) { ModelDownloadDir("") }
    }
}
