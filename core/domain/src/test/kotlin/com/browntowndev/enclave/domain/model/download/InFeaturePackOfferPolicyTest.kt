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
            failureMessage = null,
        )

    private fun assignedHealth(
        affectedSlots: List<ModelType>,
        evidence: PackRepairEvidence,
        failureMessage: String? = null,
    ): AssignedLocalPackHealth =
        AssignedLocalPackHealth(
            packId = "asset:gemma.litertlm",
            displayName = "Gemma 4 E4B",
            totalBytes = 3_486_040_064L,
            affectedSlots = affectedSlots,
            fileSpecs = listOf(sampleSpec),
            localFileNamesToClean = listOf("model.litertlm"),
            failureMessage = failureMessage,
            evidence = evidence,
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
                        failureMessage = "SHA-256 verification failed",
                        evidence =
                            PackRepairEvidence.create(hashFailedArtifactFileNames = listOf("model.litertlm")),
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
                    assignedHealth(
                        affectedSlots = listOf(ModelType.FAST, ModelType.THINKING),
                        failureMessage = "Corrupt file on disk",
                        evidence =
                            PackRepairEvidence.create(
                                missingOrInvalidFileNames = listOf("model.litertlm"),
                                hashFailedArtifactFileNames = listOf("model.litertlm"),
                            ),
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
                    assignedHealth(
                        affectedSlots = listOf(ModelType.FAST),
                        evidence = PackRepairEvidence.EMPTY,
                    ),
                offerCandidate = offerCandidate,
                decisions = emptyMap(),
                activeDownloadShas = emptySet(),
            )

        assertNull(prompt)
    }

    @Test
    fun `hash-only health carries hash repair reason and evidence into the prompt`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = true,
                assignedLocalHealth =
                    assignedHealth(
                        affectedSlots = listOf(ModelType.DEFAULT),
                        evidence =
                            PackRepairEvidence.create(
                                hashFailedArtifactFileNames = listOf("model.litertlm"),
                            ),
                    ),
                offerCandidate = offerCandidate,
                decisions = emptyMap(),
                activeDownloadShas = emptySet(),
            )

        assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
        assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, prompt?.evidence?.repairReason)
        assertEquals(listOf("model.litertlm"), prompt?.evidence?.hashFailedArtifactFileNames)
        assertEquals(emptyList<String>(), prompt?.evidence?.missingOrInvalidFileNames)
        assertEquals(emptyList<String>(), prompt?.evidence?.partialArtifactFileNames)
        assertEquals(listOf(ModelType.DEFAULT), prompt?.affectedSlots)
    }

    @Test
    fun `missing-only health carries files-missing repair reason and evidence`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = true,
                assignedLocalHealth =
                    assignedHealth(
                        affectedSlots = listOf(ModelType.MAIN),
                        evidence =
                            PackRepairEvidence.create(
                                missingOrInvalidFileNames = listOf("model.litertlm"),
                                partialArtifactFileNames = listOf("mmproj.litertlm"),
                            ),
                    ),
                offerCandidate = offerCandidate,
                decisions = emptyMap(),
                activeDownloadShas = emptySet(),
            )

        assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
        assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, prompt?.evidence?.repairReason)
        assertEquals(listOf("model.litertlm"), prompt?.evidence?.missingOrInvalidFileNames)
        assertEquals(listOf("mmproj.litertlm"), prompt?.evidence?.partialArtifactFileNames)
        assertEquals(emptyList<String>(), prompt?.evidence?.hashFailedArtifactFileNames)
    }

    @Test
    fun `health with both failure classes keeps hash reason primary and both evidence lists full`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = true,
                assignedLocalHealth =
                    assignedHealth(
                        affectedSlots = listOf(ModelType.FAST, ModelType.THINKING),
                        failureMessage = "Corrupt file on disk",
                        evidence =
                            PackRepairEvidence.create(
                                missingOrInvalidFileNames = listOf("model.litertlm"),
                                hashFailedArtifactFileNames = listOf("mmproj.litertlm"),
                                partialArtifactFileNames = listOf("mmproj.litertlm"),
                            ),
                    ),
                offerCandidate = offerCandidate,
                decisions = emptyMap(),
                activeDownloadShas = emptySet(),
            )

        assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, prompt?.evidence?.repairReason)
        assertEquals(listOf("model.litertlm"), prompt?.evidence?.missingOrInvalidFileNames)
        assertEquals(listOf("mmproj.litertlm"), prompt?.evidence?.hashFailedArtifactFileNames)
        assertEquals(listOf("mmproj.litertlm"), prompt?.evidence?.partialArtifactFileNames)
        assertEquals(listOf(ModelType.FAST, ModelType.THINKING), prompt?.affectedSlots)
    }

    @Test
    fun `health with an explicit producer reason carries that reason into the prompt`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = true,
                assignedLocalHealth =
                    assignedHealth(
                        affectedSlots = listOf(ModelType.DEFAULT),
                        evidence =
                            PackRepairEvidence.create(forcedReason = PackRepairReason.HASH_DOWNLOAD_FAILED),
                    ),
                offerCandidate = offerCandidate,
                decisions = emptyMap(),
                activeDownloadShas = emptySet(),
            )

        assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, prompt?.evidence?.repairReason)
    }

    @Test
    fun `offer-candidate repair carries producer reason and evidence into the prompt`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = false,
                assignedLocalHealth = null,
                offerCandidate =
                    offerCandidate.copy(
                        failureMessage = "SHA-256 verification failed",
                        evidence =
                            PackRepairEvidence.create(
                                hashFailedArtifactFileNames = listOf("model.litertlm"),
                                partialArtifactFileNames = listOf("clip.litertlm"),
                            ),
                    ),
                decisions = mapOf(LocalImagePackIds.SDXL to OptionalPackDecision.CHOSEN),
                activeDownloadShas = emptySet(),
            )

        assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
        assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, prompt?.evidence?.repairReason)
        assertEquals(listOf("model.litertlm"), prompt?.evidence?.hashFailedArtifactFileNames)
        assertEquals(listOf("clip.litertlm"), prompt?.evidence?.partialArtifactFileNames)
        assertEquals(emptyList<String>(), prompt?.evidence?.missingOrInvalidFileNames)
    }

    @Test
    fun `download offer carries a null repair reason and empty evidence`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = false,
                assignedLocalHealth = null,
                offerCandidate =
                    offerCandidate.copy(
                        evidence =
                            PackRepairEvidence.create(
                                hashFailedArtifactFileNames = listOf("model.litertlm"),
                            ),
                    ),
                decisions = emptyMap(),
                activeDownloadShas = emptySet(),
            )

        assertEquals(InFeaturePackOfferKind.OFFER_DOWNLOAD, prompt?.kind)
        assertNull(prompt?.evidence?.repairReason)
        assertEquals(emptyList<String>(), prompt?.evidence?.hashFailedArtifactFileNames)
        assertEquals(emptyList<String>(), prompt?.evidence?.missingOrInvalidFileNames)
        assertEquals(emptyList<String>(), prompt?.evidence?.partialArtifactFileNames)
    }

    @Test
    fun `chosen offer candidate with active download keeps offer kind instead of flipping to repair`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = false,
                assignedLocalHealth = null,
                offerCandidate =
                    offerCandidate.copy(
                        failureMessage = "Stale error",
                        evidence =
                            PackRepairEvidence.create(hashFailedArtifactFileNames = listOf("model.litertlm")),
                    ),
                decisions = mapOf("sdxl" to OptionalPackDecision.CHOSEN),
                activeDownloadShas = setOf("abc123"),
            )

        assertEquals(InFeaturePackOfferKind.OFFER_DOWNLOAD, prompt?.kind)
        assertTrue(prompt?.isDownloadInProgress == true)
        assertNull(prompt?.errorMessage)
    }

    @Test
    fun `offer repair classifies hash reason from hash list`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = false,
                assignedLocalHealth = null,
                offerCandidate =
                    offerCandidate.copy(
                        evidence =
                            PackRepairEvidence.create(hashFailedArtifactFileNames = listOf("model.litertlm")),
                    ),
                decisions = mapOf(LocalImagePackIds.SDXL to OptionalPackDecision.CHOSEN),
                activeDownloadShas = emptySet(),
            )

        assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
        assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, prompt?.evidence?.repairReason)
        assertEquals(listOf("model.litertlm"), prompt?.evidence?.hashFailedArtifactFileNames)
    }

    @Test
    fun `offer repair with missing evidence classifies files-missing reason`() {
        val prompt =
            InFeaturePackOfferPolicy.selectPrompt(
                isFeatureConfigured = false,
                assignedLocalHealth = null,
                offerCandidate =
                    offerCandidate.copy(
                        evidence =
                            PackRepairEvidence.create(missingOrInvalidFileNames = listOf("model.litertlm")),
                    ),
                decisions = mapOf(LocalImagePackIds.SDXL to OptionalPackDecision.CHOSEN),
                activeDownloadShas = emptySet(),
            )

        assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
        assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, prompt?.evidence?.repairReason)
        assertEquals(listOf("model.litertlm"), prompt?.evidence?.missingOrInvalidFileNames)
        assertEquals(emptyList<String>(), prompt?.evidence?.hashFailedArtifactFileNames)
    }
}
