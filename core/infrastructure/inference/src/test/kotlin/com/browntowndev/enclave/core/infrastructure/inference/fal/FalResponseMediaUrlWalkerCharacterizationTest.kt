package com.browntowndev.enclave.core.infrastructure.inference.fal

import com.browntowndev.enclave.domain.model.media.OutputMediaKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("characterization")
class FalResponseMediaUrlWalkerCharacterizationTest {
    private fun parse(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `known image url key yields an image candidate`() {
        val candidates =
            FalResponseMediaUrlWalker.collectUrlCandidates(
                parse("""{"image_url":"https://cdn.example/a.png"}"""),
            )

        assertEquals(1, candidates.size)
        assertEquals("https://cdn.example/a.png", candidates[0].url)
        assertEquals(OutputMediaKind.IMAGE, candidates[0].kind)
        assertEquals("image_url", candidates[0].key)
    }

    @Test
    fun `queue control urls are excluded`() {
        val candidates =
            FalResponseMediaUrlWalker.collectUrlCandidates(
                parse("""{"status_url":"https://queue.example/status"}"""),
            )

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `artifact arrays yield a candidate per media url`() {
        val candidates =
            FalResponseMediaUrlWalker.collectUrlCandidates(
                parse("""{"images":[{"url":"https://cdn.example/b.png"},{"url":"notaurl"}]}"""),
            )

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
    fun `container primitive media strings yield primary candidates`() {
        val candidates =
            FalResponseMediaUrlWalker.collectUrlCandidates(
                parse("""{"video":"https://cdn.example/v.mp4"}"""),
            )

        assertEquals(1, candidates.size)
        assertEquals(OutputMediaKind.VIDEO, candidates[0].kind)
    }

    @Test
    fun `known media url key yields candidate and queue control urls are excluded`() {
        val candidates =
            FalResponseMediaUrlWalker.collectUrlCandidates(
                parse("""{"image_url":"https://example.com/img.png","status_url":"https://example.com/status"}"""),
            )

        assertEquals(1, candidates.size)
        assertEquals("https://example.com/img.png", candidates[0].url)
        assertEquals(OutputMediaKind.IMAGE, candidates[0].kind)
        assertEquals(0, candidates[0].index)
    }

    @Test
    fun `nested payload objects are walked`() {
        val candidates =
            FalResponseMediaUrlWalker.collectUrlCandidates(
                parse("""{"data":{"video_url":"https://example.com/v.mp4"}}"""),
            )

        assertEquals(1, candidates.size)
        assertEquals("https://example.com/v.mp4", candidates[0].url)
        assertEquals(OutputMediaKind.VIDEO, candidates[0].kind)
    }

    @Test
    fun `image artifact arrays yield artifact candidates before nested url candidates`() {
        val candidates =
            FalResponseMediaUrlWalker.collectUrlCandidates(
                parse("""{"images":[{"url":"https://example.com/a.jpg"},{"url":"https://example.com/b.jpg"}]}"""),
            )

        assertEquals(
            listOf(
                "https://example.com/a.jpg",
                "https://example.com/b.jpg",
                "https://example.com/a.jpg",
                "https://example.com/b.jpg",
            ),
            candidates.map { it.url },
        )
        assertEquals(OutputMediaKind.IMAGE, candidates[0].kind)
        assertEquals(0, candidates[0].index)
        assertTrue(candidates.all { it.key == "images" || it.key == "url" })
    }
}
