package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy
import com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProvidedProviderBlockSerializerTest {
    @Test
    fun `unpinned defaults emit automatic routing shape`() {
        val provider =
            ProvidedProviderBlockSerializer.buildProviderObject(OpenRouterRoutingConfiguration())

        assertEquals(
            """{"allow_fallbacks":true,"require_parameters":false,"data_collection":"deny","zdr":false,"sort":"throughput"}""",
            provider.toString(),
        )
    }

    @Test
    fun `pinned slug emits order and only without sort and forces fallbacks off`() {
        val provider =
            ProvidedProviderBlockSerializer.buildProviderObject(
                OpenRouterRoutingConfiguration(
                    providerSort = OpenRouterProviderSort.PRICE,
                    allowFallbacks = true,
                    requireParameters = true,
                    dataCollectionPolicy = OpenRouterDataCollectionPolicy.ALLOW,
                    zeroDataRetention = true,
                    preferredProvider = "amazon-bedrock/eu-west-1",
                ),
            )

        assertEquals(
            """{"order":["amazon-bedrock/eu-west-1"],"only":["amazon-bedrock/eu-west-1"],"allow_fallbacks":false,"require_parameters":true,"data_collection":"allow","zdr":true}""",
            provider.toString(),
        )
    }

    @Test
    fun `pinned slug is trimmed before use`() {
        val provider =
            ProvidedProviderBlockSerializer.buildProviderObject(
                OpenRouterRoutingConfiguration(preferredProvider = "  anthropic  "),
            )

        assertEquals(JsonPrimitive("anthropic"), (provider["order"] as kotlinx.serialization.json.JsonArray)[0])
        assertEquals(JsonPrimitive(false), provider["allow_fallbacks"])
    }

    @Test
    fun `invalid slugs fall back to unpinned automatic routing`() {
        val invalidSlugs = listOf("", "   ", "..", "a/../b", "a//b", "/anthropic", "anthropic/", "bad slug!", "a b", "-leading", ".hidden")
        invalidSlugs.forEach { slug ->
            val provider =
                ProvidedProviderBlockSerializer.buildProviderObject(
                    OpenRouterRoutingConfiguration(preferredProvider = slug),
                )
            assertNull(provider["order"], "slug <$slug> must not pin order")
            assertNull(provider["only"], "slug <$slug> must not pin only")
            assertEquals(JsonPrimitive("throughput"), provider["sort"], "slug <$slug> must stay unpinned")
        }
    }

    @Test
    fun `trailing and doubled separator slugs degrade to automatic routing`() {
        val invalidSlugs = listOf("foo-", "a.-b", "a__b", "a..b", "anthropic.", "a/b-", "a//b", "a/-b")
        invalidSlugs.forEach { slug ->
            val provider =
                ProvidedProviderBlockSerializer.buildProviderObject(
                    OpenRouterRoutingConfiguration(preferredProvider = slug),
                )
            assertNull(provider["order"], "slug <$slug> must not pin order")
            assertNull(provider["only"], "slug <$slug> must not pin only")
            assertEquals(JsonPrimitive("throughput"), provider["sort"], "slug <$slug> must stay unpinned")
        }
    }

    @Test
    fun `over-length slug degrades to automatic routing`() {
        val slug = "a".repeat(65)
        val provider =
            ProvidedProviderBlockSerializer.buildProviderObject(
                OpenRouterRoutingConfiguration(preferredProvider = slug),
            )

        assertNull(provider["order"])
        assertNull(provider["only"])
        assertEquals(JsonPrimitive("throughput"), provider["sort"])
        assertNull(ProvidedProviderBlockSerializer.sanitizedSlug(slug))
        assertEquals("a".repeat(64), ProvidedProviderBlockSerializer.sanitizedSlug("a".repeat(64)))
    }

    @Test
    fun `valid slug segments accept dots underscores and dashes after first character`() {
        assertEquals("google-vertex/global_v2.1", ProvidedProviderBlockSerializer.sanitizedSlug("google-vertex/global_v2.1"))
        assertNull(ProvidedProviderBlockSerializer.sanitizedSlug("a..b/c"))
        assertNull(ProvidedProviderBlockSerializer.sanitizedSlug(null))
    }

    @Test
    fun `attach installs provider at top level of inner body`() {
        val inner =
            buildJsonObject {
                put("model", "anthropic/claude-sonnet-4.5")
                put("stream", true)
            }

        val attached =
            ProvidedProviderBlockSerializer.attach(
                inner,
                OpenRouterRoutingConfiguration(preferredProvider = "anthropic"),
            )

        val parsed = Json.parseToJsonElement(attached.toString()) as JsonObject
        assertEquals(JsonPrimitive("anthropic/claude-sonnet-4.5"), parsed["model"])
        assertTrue(parsed["provider"] is JsonObject)
        assertNull(parsed["provider"]?.let { (it as JsonObject)["models"] })
    }

    @Test
    fun `model id reads from inner body model key`() {
        val inner = buildJsonObject { put("model", "openai/gpt-5") }

        assertEquals("openai/gpt-5", ProvidedProviderBlockSerializer.modelIdOf(inner))
        assertNull(ProvidedProviderBlockSerializer.modelIdOf(buildJsonObject { put("stream", true) }))
    }
}
