package com.browntowndev.enclave.core.infrastructure.data.toolsearch

import com.browntowndev.enclave.core.infrastructure.data.repository.MediaToolDefinitionFactoryImpl
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.domain.search.ToolBm25Index
import com.browntowndev.enclave.domain.search.ToolCosineSimilarity
import com.browntowndev.enclave.domain.search.toSearchDocument
import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-975 hidden-family discovery battery: the exact activation terms named
 * in the ToolFamilyPromptHints registry hints (:core:application) must
 * resolve to their tools at the shipped thresholds (TAU_BM25 1.5 /
 * TAU_EMBED 0.55) over a full chat catalog built from the actual
 * ToolDefinition descriptions the preparer ships — including the
 * factory-built media definitions (the domain GENERATE_* constants are
 * replaced the way ChatInferenceRequestPreparer builds them). Every term
 * must be a verbatim substring of its family's rendered hint; keep the
 * hint text, the application-side registry test, and these cases in sync.
 */
class HiddenFamilyToolSearchBatteryTest {
    private val resolver = ToolSearchResolverImpl()

    private val mediaFactory = MediaToolDefinitionFactoryImpl(FakeGetProviderCapabilitiesUseCase())
    private val definitions =
        ToolDefinition.ALL_TOOLS.filter { it.name !in MEDIA_TOOL_NAMES } +
            listOf(
                mediaFactory.buildImageToolDefinition("openai"),
                mediaFactory.buildVideoToolDefinition("google"),
                mediaFactory.buildMusicToolDefinition(),
            )
    private val catalog = definitions.map { it.catalogEntry() }
    private val documents = catalog.map { it.toSearchDocument() }
    private val embeddingsByToolName =
        definitions.mapIndexed { index, definition -> definition.name to unitVector(index) }.toMap()

    private fun snapshot(): ToolSearchIndexSnapshot =
        ToolSearchIndexSnapshot(
            documents = documents,
            bm25 = ToolBm25Index.build(documents),
            embeddingsByToolName = embeddingsByToolName,
        )

    private fun unitVector(dim: Int): FloatArray {
        val vector = FloatArray(ToolSearchThresholds.EMBEDDING_DIMENSION)
        vector[dim] = 1.0f
        return ToolCosineSimilarity.l2Normalize(vector)
    }

    private suspend fun resolve(
        query: String,
        embeddingEngine: FakeEmbeddingEngine,
    ): JsonObject =
        Json
            .parseToJsonElement(
                resolver
                    .resolve(
                        query = query,
                        limit = 5,
                        toolCatalog = catalog,
                        activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                        searchIndex = snapshot(),
                        embeddingEngine = embeddingEngine,
                        strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                    ).resultJson,
            ).jsonObject

    private fun firstMatchName(json: JsonObject): String? =
        json["matches"]
            ?.jsonArray
            ?.firstOrNull()
            ?.jsonObject
            ?.get("name")
            ?.jsonPrimitive
            ?.content

    private fun activatedNames(json: JsonObject): List<String> =
        json["activated_tools"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }

    @Test
    fun `bm25 battery queries activate the expected hidden-family tool`() =
        runTest {
            BM25_CASES.forEach { (query, expected) ->
                val embeddingEngine = FakeEmbeddingEngine()
                val json = resolve(query, embeddingEngine)
                assertAll(
                    {
                        assertEquals(expected, firstMatchName(json), "query: " + query + " result: " + json)
                    },
                    {
                        assertTrue(
                            activatedNames(json).contains(expected),
                            "query: " + query + " activated: " + activatedNames(json),
                        )
                    },
                    {
                        assertTrue(
                            embeddingEngine.queries.isEmpty(),
                            "BM25 case fell back to embedding for query: " + query,
                        )
                    },
                )
            }
        }

    private companion object {
        val MEDIA_TOOL_NAMES =
            setOf(
                ToolDefinition.GENERATE_IMAGE.name,
                ToolDefinition.GENERATE_VIDEO.name,
                ToolDefinition.GENERATE_MUSIC.name,
            )

        // Each query is the exact activation term named in the corresponding
        // ToolFamilyPromptHints hint text (application-side test pins this).
        val BM25_CASES =
            listOf(
                // coding (ENC-974 hint already pinned in CacToolSearchBatteryTest)
                ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY to ToolDefinition.START_CODING_SESSION.name,
                // memory/chat family
                "manage memories" to ToolDefinition.MANAGE_MEMORIES.name,
                "search chat history" to ToolDefinition.SEARCH_CHAT_HISTORY.name,
                "search messages in a specific chat" to ToolDefinition.SEARCH_CHAT.name,
                "get surrounding message context" to ToolDefinition.GET_MESSAGE_CONTEXT.name,
                // X companions (search_x_recent itself is out of registry scope)
                "fetch a full X thread" to ToolDefinition.X_GET_THREAD.name,
                "see what is trending" to ToolDefinition.X_TRENDING.name,
                "list a user's recent tweets" to ToolDefinition.X_USER_TWEETS.name,
                "search mentions of a user" to ToolDefinition.X_MENTION_SEARCH.name,
                // media kinds (factory-built definitions)
                "generate an image" to ToolDefinition.GENERATE_IMAGE.name,
                "generate a video" to ToolDefinition.GENERATE_VIDEO.name,
                "generate music" to ToolDefinition.GENERATE_MUSIC.name,
            )
    }

    /** Subclass fake returning canned capabilities per provider id (mirrors MediaToolDefinitionFactoryImplTest). */
    private class FakeGetProviderCapabilitiesUseCase : GetProviderCapabilitiesUseCase() {
        private val capabilitiesByProviderId =
            mapOf<String?, ProviderCapabilities>(
                "openai" to
                    ProviderCapabilities(
                        supportedAspectRatios = listOf(AspectRatio.ONE_ONE, AspectRatio.SIXTEEN_NINE),
                        supportedImageQualities = listOf(GenerationQuality.SPEED, GenerationQuality.HD),
                        supportedVideoQualities = emptyList(),
                        supportedVideoResolutions = emptyList(),
                        supportedVideoDurations = emptyList(),
                        supportsVideo = false,
                    ),
                "google" to
                    ProviderCapabilities(
                        supportedAspectRatios = listOf(AspectRatio.SIXTEEN_NINE),
                        supportedImageQualities = emptyList(),
                        supportedVideoQualities = listOf(GenerationQuality.QUALITY),
                        supportedVideoResolutions = listOf("1080p"),
                        supportedVideoDurations = listOf(6, 12),
                        supportsVideo = true,
                    ),
            )

        override fun invoke(providerId: String?): ProviderCapabilities =
            capabilitiesByProviderId[providerId] ?: super.invoke(providerId)
    }
}
