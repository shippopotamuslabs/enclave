package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InFeaturePackOfferPolicyTest {
    private val sampleSpec =
        DownloadFileSpec(
            remoteFileName = "model.litertlm",
            localFileName = "model.litertlm",
            sha256 = "abc123",
            sizeInBytes = 2_000_000_000L,
        )

    private val offerCandidate =
        OfferCandidatePack(
            packId = LocalImagePackIds.SDXL,
            displayName = "Stable Diffusion XL (NPU)",
            totalBytes = 3_504_486_107L,
            fileSpecs = listOf(sampleSpec),
            localFileNamesToClean = listOf("model.litertlm"),
            hasPartialOrHashFailure = false,
            failureMessage = null,
        )

    @Test
    fun `unconfigured not-chosen candidate produces download offer`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = false,
                assignedLocalHealth = null,
                offerCandidate = offerCandidate,
                decisions = emptyMap(),
                activeDownloadShas = emptySet(),
            )

        assertEquals(InFeaturePackOfferKind.OFFER_DOWNLOAD, prompt?.kind)
        assertEquals(LocalImagePackIds.SDXL, prompt?.packId)
        assertFalse(prompt?.isDownloadInProgress == true)
    }

    @Test
    fun `declined candidate stays silent when unconfigured`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = false,
                assignedLocalHealth = null,
                offerCandidate = offerCandidate,
                decisions = mapOf(LocalImagePackIds.SDXL to OptionalPackDecision.DECLINED),
                activeDownloadShas = emptySet(),
            )

        assertNull(prompt)
    }

    @Test
    fun `chosen unconfigured candidate with hash failure surfaces repair offer`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = false,
                assignedLocalHealth = null,
                offerCandidate =
                    offerCandidate.copy(
                        hasPartialOrHashFailure = true,
                        failureMessage = "SHA-256 verification failed",
                    ),
                decisions = mapOf(LocalImagePackIds.SDXL to OptionalPackDecision.CHOSEN),
                activeDownloadShas = emptySet(),
            )

        assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
        assertEquals("SHA-256 verification failed", prompt?.errorMessage)
    }

    @Test
    fun `assigned missing or hash-failed local pack surfaces repair offer even when feature is configured`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = true,
                assignedLocalHealth =
                    AssignedLocalPackHealth(
                        packId = "asset:gemma.litertlm",
                        displayName = "Gemma 4 E4B",
                        totalBytes = 3_486_040_064L,
                        affectedSlots = listOf(ModelType.FAST, ModelType.THINKING),
                        fileSpecs = listOf(sampleSpec),
                        localFileNamesToClean = listOf("model.litertlm"),
                        isMissingOrCorrupt = true,
                        hasHashOrDownloadFailure = true,
                        failureMessage = "Corrupt file on disk",
                    ),
                offerCandidate = offerCandidate,
                decisions = mapOf("asset:gemma.litertlm" to OptionalPackDecision.DECLINED),
                activeDownloadShas = setOf("ABC123"),
            )

        assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
        assertEquals(listOf(ModelType.FAST, ModelType.THINKING), prompt?.affectedSlots)
        assertEquals("Corrupt file on disk", prompt?.errorMessage)
        assertTrue(prompt?.isDownloadInProgress == true)
    }

    @Test
    fun `configured BYOK or healthy local pack returns null`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = true,
                assignedLocalHealth =
                    AssignedLocalPackHealth(
                        packId = "asset:gemma.litertlm",
                        displayName = "Gemma 4 E4B",
                        totalBytes = 3_486_040_064L,
                        affectedSlots = listOf(ModelType.FAST),
                        fileSpecs = listOf(sampleSpec),
                        localFileNamesToClean = listOf("model.litertlm"),
                        isMissingOrCorrupt = false,
                        hasHashOrDownloadFailure = false,
                    ),
                offerCandidate = offerCandidate,
                decisions = emptyMap(),
                activeDownloadShas = emptySet(),
            )

        assertNull(prompt)
    }

    @Test
    fun `chosen offer candidate with active download keeps offer kind instead of flipping to repair`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = false,
                assignedLocalHealth = null,
                offerCandidate = offerCandidate.copy(hasPartialOrHashFailure = true, failureMessage = "Stale error"),
                decisions = mapOf("sdxl" to OptionalPackDecision.CHOSEN),
                activeDownloadShas = setOf("abc123"),
            )

        assertEquals(InFeaturePackOfferKind.OFFER_DOWNLOAD, prompt?.kind)
        assertTrue(prompt?.isDownloadInProgress == true)
        assertNull(prompt?.errorMessage)
    }
}
