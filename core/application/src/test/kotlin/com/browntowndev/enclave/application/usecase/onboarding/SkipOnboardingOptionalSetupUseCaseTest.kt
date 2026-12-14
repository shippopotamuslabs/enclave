package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class SkipOnboardingOptionalSetupUseCaseTest {
    private val modelConfigFetcher = FakeModelConfigFetcher()

    @Test
    @DisplayName("OB-20 — optional pack ids cover catalog packs and standalone optional assets only")
    fun `OB-20 optional pack ids cover packs and standalone optional assets only`() {
        val catalog = optionalCatalog()

        assertEquals(
            setOf(ModelPackTestFixtures.PACK_ID, "asset:${STANDALONE_OPTIONAL_FILE}"),
            catalog.optionalPackIds(),
        )
    }

    @Test
    @DisplayName("OB-21 — skipping records not chosen for every optional pack and asset")
    fun `OB-21 skipping records not chosen for optional packs and assets`() =
        runTest {
            modelConfigFetcher.persistedCatalogResult = Result.success(optionalCatalog())
            val decisionPort =
                FakeOptionalPackDecisionPort(
                    mapOf(
                        ModelPackTestFixtures.PACK_ID to OptionalPackDecision.DECLINED,
                        "asset:$STANDALONE_OPTIONAL_FILE" to OptionalPackDecision.CHOSEN,
                    ),
                )
            val useCase = SkipOnboardingOptionalSetupUseCase(modelConfigFetcher, decisionPort)

            useCase()

            assertEquals(OptionalPackDecision.NOT_CHOSEN, decisionPort.getDecision(ModelPackTestFixtures.PACK_ID))
            assertEquals(
                OptionalPackDecision.NOT_CHOSEN,
                decisionPort.getDecision("asset:$STANDALONE_OPTIONAL_FILE"),
            )
            assertEquals(emptyMap<String, OptionalPackDecision>(), decisionPort.getDecisions())
        }

    @Test
    @DisplayName("OB-22 — missing persisted catalog leaves stored decisions untouched")
    fun `OB-22 missing persisted catalog leaves decisions untouched`() =
        runTest {
            val decisionPort =
                FakeOptionalPackDecisionPort(
                    mapOf(ModelPackTestFixtures.PACK_ID to OptionalPackDecision.DECLINED),
                )
            val useCase = SkipOnboardingOptionalSetupUseCase(modelConfigFetcher, decisionPort)

            useCase()

            assertEquals(OptionalPackDecision.DECLINED, decisionPort.getDecision(ModelPackTestFixtures.PACK_ID))
        }

    @Test
    @DisplayName("OB-23 — essential assets are never recorded as skipped")
    fun `OB-23 essential assets are never recorded as skipped`() =
        runTest {
            val essentialId = "asset:${ModelPackTestFixtures.WHISPER_SHA}"
            modelConfigFetcher.persistedCatalogResult =
                Result.success(
                    ParsedModelCatalog(
                        assets = listOf(ModelPackTestFixtures.whisperAsset()),
                        packs = emptyList(),
                    ),
                )
            val decisionPort = FakeOptionalPackDecisionPort(mapOf(essentialId to OptionalPackDecision.DECLINED))
            val useCase = SkipOnboardingOptionalSetupUseCase(modelConfigFetcher, decisionPort)

            useCase()

            assertEquals(OptionalPackDecision.DECLINED, decisionPort.getDecision(essentialId))
        }

    private fun optionalCatalog(): ParsedModelCatalog =
        ParsedModelCatalog(
            assets =
                listOf(
                    ModelPackTestFixtures.diffusionAsset(),
                    ModelPackTestFixtures.whisperAsset(),
                    standaloneOptionalAsset(),
                ),
            packs = listOf(ModelPackTestFixtures.sd15Pack()),
        )

    private fun standaloneOptionalAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("standalone-chat"),
                    huggingFaceModelName = "hf/standalone-chat",
                    remoteFileName = STANDALONE_OPTIONAL_FILE,
                    localFileName = STANDALONE_OPTIONAL_FILE,
                    sha256 = "standalone-chat-sha",
                    sizeInBytes = 100L,
                    modelFileFormat = ModelFileFormat.BIN,
                    requirement = CatalogAssetRequirement.OPTIONAL,
                ),
            configurations = emptyList(),
        )

    private companion object {
        const val STANDALONE_OPTIONAL_FILE = "standalone-chat.gguf"
    }
}
