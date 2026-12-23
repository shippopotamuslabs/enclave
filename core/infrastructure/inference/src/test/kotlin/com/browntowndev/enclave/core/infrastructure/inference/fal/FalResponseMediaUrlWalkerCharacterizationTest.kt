package com.browntowndev.enclave.core.infrastructure.inference.fal

import com.browntowndev.enclave.domain.model.media.OutputMediaKind
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

class FalResponseMediaUrlWalkerCharacterizationTest {
    @Test
    @Tag("characterization")
    fun `known image url key yields an image candidate`() {
        val root = Json.parseToJsonElement("""{"image_url":"https://cdn.example/a.png"}""")

        val candidates = FalResponseMediaUrlWalker.collectUrlCandidates(root)

        assertEquals(1, candidates.size)
        assertEquals("https://cdn.example/a.png", candidates[0].url)
        assertEquals(OutputMediaKind.IMAGE, candidates[0].kind)
        assertEquals("image_url", candidates[0].key)
    }

    @Test
    @Tag("characterization")
    fun `queue control urls are excluded`() {
        val root = Json.parseToJsonElement("""{"status_url":"https://queue.example/status"}""")

        val candidates = FalResponseMediaUrlWalker.collectUrlCandidates(root)

        assertTrue(candidates.isEmpty())
    }

    @Test
    @Tag("characterization")
    fun `artifact arrays yield a candidate per media url`() {
        val root = Json.parseToJsonElement("""{"images":[{"url":"https://cdn.example/b.png"},{"url":"notaurl"}]}""")

        val candidates = FalResponseMediaUrlWalker.collectUrlCandidates(root)

        assertEquals(
            listOf("https://cdn.example/b.png", "https://cdn.example/b.png", "notaurl"),
            candidates.map { it.url },
        )
        assertEquals(
            listOf(OutputMediaKind.IMAGE, OutputMediaKind.ANY, OutputMediaKind.ANY),
            candidates.map { it.kind },
        )
    }

    @Test
    @Tag("characterization")
    fun `container primitive media strings yield primary candidates`() {
        val root = Json.parseToJsonElement("""{"video":"https://cdn.example/v.mp4"}""")

        val candidates = FalResponseMediaUrlWalker.collectUrlCandidates(root)

        assertEquals(1, candidates.size)
        assertEquals(OutputMediaKind.VIDEO, candidates[0].kind)
    }
}
