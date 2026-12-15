package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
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
            setOf(ModelPackTestFixtures.PACK_ID, "asset:${ModelPackTestFixtures.STANDALONE_OPTIONAL_FILE}"),
            catalog.optionalPackDecisionIds(),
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
                        "asset:${ModelPackTestFixtures.STANDALONE_OPTIONAL_FILE}" to OptionalPackDecision.CHOSEN,
                    ),
                )
            val useCase = SkipOnboardingOptionalSetupUseCase(modelConfigFetcher, decisionPort)

            useCase()

            assertEquals(OptionalPackDecision.NOT_CHOSEN, decisionPort.getDecision(ModelPackTestFixtures.PACK_ID))
            assertEquals(
                OptionalPackDecision.NOT_CHOSEN,
                decisionPort.getDecision("asset:${ModelPackTestFixtures.STANDALONE_OPTIONAL_FILE}"),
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

    @Test
    @DisplayName("OB-28 - skipping resets standalone assets under fallback decision keys")
    fun `OB-28 skipping resets standalone assets under fallback decision keys`() =
        runTest {
            val base = ModelPackTestFixtures.standaloneOptionalAsset()
            val localOnly =
                base.copy(
                    metadata =
                        base.metadata.copy(
                            remoteFileName = "",
                            localFileName = "local-only.gguf",
                            sha256 = "local-only-sha",
                        ),
                )
            val shaOnly =
                base.copy(
                    metadata =
                        base.metadata.copy(
                            remoteFileName = "",
                            localFileName = "",
                            sha256 = "sha-only-sha",
                        ),
                )
            modelConfigFetcher.persistedCatalogResult =
                Result.success(
                    ParsedModelCatalog(
                        assets = listOf(localOnly, shaOnly),
                        packs = emptyList(),
                    ),
                )
            val decisionPort =
                FakeOptionalPackDecisionPort(
                    mapOf(
                        "asset:local-only.gguf" to OptionalPackDecision.DECLINED,
                        "asset:sha-only-sha" to OptionalPackDecision.CHOSEN,
                    ),
                )

            SkipOnboardingOptionalSetupUseCase(modelConfigFetcher, decisionPort)()

            assertEquals(OptionalPackDecision.NOT_CHOSEN, decisionPort.getDecision("asset:local-only.gguf"))
            assertEquals(OptionalPackDecision.NOT_CHOSEN, decisionPort.getDecision("asset:sha-only-sha"))
            assertEquals(emptyMap<String, OptionalPackDecision>(), decisionPort.getDecisions())
        }

    private fun optionalCatalog(): ParsedModelCatalog =
        ParsedModelCatalog(
            assets =
                listOf(
                    ModelPackTestFixtures.diffusionAsset(),
                    ModelPackTestFixtures.whisperAsset(),
                    ModelPackTestFixtures.standaloneOptionalAsset(),
                ),
            packs = listOf(ModelPackTestFixtures.sd15Pack()),
        )

}
