package com.browntowndev.enclave.core.infrastructure.data.repository

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileInputStream

/**
 * ENC-1042: the shipped `remote_config_defaults.xml` must parse to
 * the six enabled ids and six defaults. Robolectric (already a
 * data-module test dependency) runs the real XmlPullParserFactory;
 * parsing goes through the production multi-chunk TEXT accumulation
 * in [parseBundledDefaultsXml].
 */
@ExtendWith(RobolectricExtension::class)
class ProvidedRosterBundledDefaultsTest {
    @Test
    fun `bundled remote config defaults parse to the six enabled ids`() {
        // Robolectric (already a data-module test dependency) so the
        // real XmlPullParserFactory runs: parse the shipped file
        // through the production multi-chunk TEXT accumulation in
        // parseBundledDefaultsXml.
        val file =
            listOf(
                File("src/main/res/xml/remote_config_defaults.xml"),
                File("core/infrastructure/data/src/main/res/xml/remote_config_defaults.xml"),
            ).firstOrNull { it.isFile }
                ?: error("remote_config_defaults.xml not found from ${File("").absolutePath}")

        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        val parser = factory.newPullParser()
        val parsed =
            FileInputStream(file).use { input ->
                parser.setInput(input, null)
                parseBundledDefaultsXml(parser)
            }

        val expectedIds =
            listOf(
                "google/gemini-3-flash-preview",
                "google/gemini-3.1-pro-preview",
                "anthropic/claude-sonnet-4.5",
                "openai/gpt-5",
                "deepseek/deepseek-chat-v3.1",
                "x-ai/grok-4.20",
            )
        assertNotNull(parsed)
        assertEquals(expectedIds, parsed?.roster?.map { it.modelId })
        assertEquals(expectedIds.toSet(), parsed?.defaultEnabledModelIds)
    }
}
