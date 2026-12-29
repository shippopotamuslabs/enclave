package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Pins the ENC-1197 icon/title taxonomy for every category and the unknown fallback. */
class ToolVisualsTest {
    @Test
    fun `every real tool declares visuals and the universe is 35 tools`() {
        assertEquals(35, ToolDefinition.ALL_TOOLS.size)
        ToolDefinition.ALL_TOOLS.forEach { tool ->
            val visual = ToolVisuals.forDefinition(tool)
            assertTrue(visual.title.isNotBlank(), "blank title for ${tool.name}")
            assertTrue(!visual.title.endsWith("..."), "ellipsis kept for ${tool.name}")
            assertTrue(
                visual.icon != ToolIconToken.BUILD || tool.categories.isEmpty(),
                "category-less icon for ${tool.name}",
            )
        }
    }

    @Test
    fun `web tools split search and globe`() {
        assertEquals(ToolIconToken.SEARCH, ToolVisuals.forToolName("web_search").icon)
        assertEquals(ToolTintToken.SKY, ToolVisuals.forToolName("web_search").tint)
        assertEquals(ToolIconToken.GLOBE, ToolVisuals.forToolName("web_extract").icon)
        assertEquals(ToolTintToken.TEAL, ToolVisuals.forToolName("web_extract").tint)
    }

    @Test
    fun `x tools use alternate email`() {
        val xTools =
            listOf("search_x_recent", "x_get_thread", "x_trending", "x_user_tweets", "x_mention_search")
        xTools.forEach { name ->
            assertEquals(ToolIconToken.ALTERNATE_EMAIL, ToolVisuals.forToolName(name).icon, name)
            assertEquals(ToolCategory.X, ToolVisuals.forToolName(name).category, name)
        }
    }

    @Test
    fun `coding tools use terminal`() {
        ToolDefinition.CODING_TOOLS.forEach { tool ->
            assertEquals(ToolIconToken.TERMINAL, ToolVisuals.forToolName(tool.name).icon, tool.name)
        }
        assertEquals(12, ToolDefinition.CODING_TOOLS.size)
    }

    @Test
    fun `artifact memory vision context discovery categories map`() {
        assertEquals(ToolIconToken.DESCRIPTION, ToolVisuals.forToolName("start_artifact").icon)
        assertEquals(ToolIconToken.HISTORY, ToolVisuals.forToolName("search_chat").icon)
        assertEquals(ToolIconToken.HISTORY, ToolVisuals.forToolName("manage_memories").icon)
        assertEquals(ToolIconToken.IMAGE_SEARCH, ToolVisuals.forToolName("attached_image_inspect").icon)
        assertEquals(ToolIconToken.LINK, ToolVisuals.forToolName("read_context_reference").icon)
        assertEquals(ToolIconToken.EXTENSION, ToolVisuals.forToolName("tool_discovery_tool").icon)
    }

    @Test
    fun `media tools split image movie music`() {
        assertEquals(ToolIconToken.IMAGE, ToolVisuals.forToolName("generate_image").icon)
        assertEquals(ToolIconToken.MOVIE, ToolVisuals.forToolName("generate_video").icon)
        assertEquals(ToolIconToken.MUSIC_NOTE, ToolVisuals.forToolName("generate_music").icon)
    }

    @Test
    fun `library tools use noun title overrides`() {
        assertEquals("Library search", ToolVisuals.forToolName("search_library").title)
        assertEquals("Saved documents", ToolVisuals.forToolName("list_library_documents").title)
        assertEquals("Attached document", ToolVisuals.forToolName("attach_library_document").title)
    }

    @Test
    fun `titles strip ellipsis and use noun overrides`() {
        assertEquals("Web search", ToolVisuals.forToolName("web_search").title)
        assertEquals("Web page", ToolVisuals.forToolName("web_extract").title)
        assertEquals("New document", ToolVisuals.forToolName("start_artifact").title)
        assertEquals("Image", ToolVisuals.forToolName("generate_image").title)
        assertEquals("Memories", ToolVisuals.forToolName("manage_memories").title)
        assertEquals("Message context", ToolVisuals.forToolName("get_message_context").title)
    }

    @Test
    fun `future web and media tools fall back to build instead of guessing`() {
        val futureWeb = ToolVisuals.forDefinition(ToolDefinition.WEB_SEARCH.copy(name = "future_web_tool"))
        assertEquals(ToolIconToken.BUILD, futureWeb.icon)
        val futureMedia = ToolVisuals.forDefinition(ToolDefinition.GENERATE_IMAGE.copy(name = "future_media_tool"))
        assertEquals(ToolIconToken.BUILD, futureMedia.icon)
    }

    @Test
    fun `unknown tool falls back to build wrench with humanized title`() {
        val visual = ToolVisuals.forToolName("some_future_tool")
        assertEquals(ToolIconToken.BUILD, visual.icon)
        assertEquals(ToolTintToken.SLATE, visual.tint)
        assertEquals("Some Future Tool", visual.title)
        assertEquals(null, visual.category)
    }
}
