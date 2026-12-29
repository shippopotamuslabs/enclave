package com.browntowndev.enclave.core.infrastructure.data.toolsearch

import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.infrastructure.data.repository.MediaToolDefinitionFactoryImpl
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolFamily
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/**
 * ENC-978 hidden-family discovery battery: the exact activation terms named
 * in the ToolFamily hints (domain terms, infrastructure rendering) must resolve to their
 * tools at the shipped thresholds (TAU_BM25 1.5 / TAU_EMBED 0.55) over a full
 * chat catalog built from the actual ToolDefinition descriptions the
 * preparer ships — including the factory-built media definitions (the domain
 * GENERATE_* constants are replaced the way ChatInferenceRequestPreparer
 * builds them). Every term is a verbatim substring of its family's rendered
 * hint; the cases below read the term lists from the domain [ToolFamily]
 * entries so hint text and battery cannot drift. Resolution and assertion plumbing live in
 * [ToolSearchBatteryHarness].
 */
class HiddenFamilyToolSearchBatteryTest {
    private val mediaFactory = MediaToolDefinitionFactoryImpl(FakeGetProviderCapabilitiesUseCase())
    private val harness =
        ToolSearchBatteryHarness(
            ToolDefinition.ALL_TOOLS.filter { it.name !in MEDIA_TOOL_NAMES } +
                listOf(
                    mediaFactory.buildImageToolDefinition("openai"),
                    mediaFactory.buildVideoToolDefinition("google"),
                    mediaFactory.buildMusicToolDefinition(),
                ),
        )

    @Test
    fun `bm25 battery queries activate the expected hidden-family tool`() =
        runTest {
            harness.assertBm25Cases(BM25_CASES)
        }

    private companion object {
        val MEDIA_TOOL_NAMES = ToolFamily.MEDIA.anchorToolNames.toSet()

        // Each query is the exact activation term named in the corresponding
        // ToolFamily hint text (domain ToolFamilyTest pins the literals).
        // Memory terms zip with their expected tools in hint order; X and
        // media terms zip directly with their anchor tool names.
        val BM25_CASES =
            listOf(
                // coding (ENC-974 hint already pinned in CacToolSearchBatteryTest)
                ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY to ToolDefinition.START_CODING_SESSION.name,
            ) +
                ToolFamily.MEMORY.activationTerms.zip(
                    listOf(
                        ToolDefinition.MANAGE_MEMORIES.name,
                        ToolDefinition.SEARCH_CHAT_HISTORY.name,
                        ToolDefinition.SEARCH_CHAT.name,
                        ToolDefinition.GET_MESSAGE_CONTEXT.name,
                    ),
                ) +
                // X companions (search_x_recent itself is not an anchor)
                ToolFamily.X_COMPANION.activationTerms.zip(ToolFamily.X_COMPANION.anchorToolNames) +
                // media kinds (factory-built definitions)
                ToolFamily.MEDIA.activationTerms.zip(ToolFamily.MEDIA.anchorToolNames) +
                // library documents (ENC-1093)
                ToolFamily.LIBRARY.activationTerms.zip(ToolFamily.LIBRARY.anchorToolNames)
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

        override fun invoke(providerId: String?): ProviderCapabilities = capabilitiesByProviderId[providerId] ?: super.invoke(providerId)
    }
}
