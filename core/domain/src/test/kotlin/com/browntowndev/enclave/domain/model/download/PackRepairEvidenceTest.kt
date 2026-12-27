package com.browntowndev.enclave.domain.model.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PackRepairEvidenceTest {
    @Test
    fun `duplicate ids collapse with first-occurrence order through the factory`() {
        val evidence =
            PackRepairEvidence.create(
                missingOrInvalidFileNames = listOf("a.bin", "b.bin", "a.bin", "c.bin", "b.bin"),
                hashFailedArtifactFileNames = listOf("x.bin", "x.bin", "y.bin"),
                partialArtifactFileNames = listOf("p.bin", "q.bin", "p.bin"),
            )

        assertEquals(listOf("a.bin", "b.bin", "c.bin"), evidence.missingOrInvalidFileNames)
        assertEquals(listOf("x.bin", "y.bin"), evidence.hashFailedArtifactFileNames)
        assertEquals(listOf("p.bin", "q.bin"), evidence.partialArtifactFileNames)
    }

    @Test
    fun `EMPTY carries no reason and empty lists`() {
        assertNull(PackRepairEvidence.EMPTY.repairReason)
        assertTrue(PackRepairEvidence.EMPTY.missingOrInvalidFileNames.isEmpty())
        assertTrue(PackRepairEvidence.EMPTY.hashFailedArtifactFileNames.isEmpty())
        assertTrue(PackRepairEvidence.EMPTY.partialArtifactFileNames.isEmpty())
        assertEquals(PackRepairEvidence.create(), PackRepairEvidence.EMPTY)
    }

    @Test
    fun `value equality covers normalised lists and reason`() {
        val withDuplicates =
            PackRepairEvidence.create(
                missingOrInvalidFileNames = listOf("a.bin", "a.bin"),
            )
        val deduplicated =
            PackRepairEvidence.create(
                missingOrInvalidFileNames = listOf("a.bin"),
            )

        assertEquals(deduplicated, withDuplicates)
        assertEquals(deduplicated.hashCode(), withDuplicates.hashCode())
        assertNotEquals(
            deduplicated,
            PackRepairEvidence.create(
                missingOrInvalidFileNames = listOf("other.bin"),
            ),
        )
        assertNotEquals(
            deduplicated,
            PackRepairEvidence.create(
                forcedReason = PackRepairReason.HASH_DOWNLOAD_FAILED,
                missingOrInvalidFileNames = listOf("a.bin"),
            ),
        )
    }

    @Test
    fun `forced hash reason classifies the hash reason and keeps the normalised lists`() {
        val evidence =
            PackRepairEvidence.create(
                forcedReason = PackRepairReason.HASH_DOWNLOAD_FAILED,
                missingOrInvalidFileNames = listOf("a.bin", "a.bin", "b.bin"),
                hashFailedArtifactFileNames = listOf("x.bin"),
            )

        assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, evidence.repairReason)
        assertEquals(listOf("a.bin", "b.bin"), evidence.missingOrInvalidFileNames)
        assertEquals(listOf("x.bin"), evidence.hashFailedArtifactFileNames)
        assertTrue(evidence.partialArtifactFileNames.isEmpty())
    }

    @Test
    fun `factory classifies from the evidence lists and forced reasons`() {
        val hashFromList =
            PackRepairEvidence.create(hashFailedArtifactFileNames = listOf("x.bin"))
        val hashWithMissing =
            PackRepairEvidence.create(
                hashFailedArtifactFileNames = listOf("x.bin"),
                missingOrInvalidFileNames = listOf("a.bin"),
            )
        val filesFromMissing =
            PackRepairEvidence.create(missingOrInvalidFileNames = listOf("a.bin"))
        val filesFromPartial =
            PackRepairEvidence.create(partialArtifactFileNames = listOf("p.bin"))
        val hashFromForced = PackRepairEvidence.create(forcedReason = PackRepairReason.HASH_DOWNLOAD_FAILED)
        val filesFromForced = PackRepairEvidence.create(forcedReason = PackRepairReason.FILES_MISSING_OR_INVALID)

        assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, hashFromList.repairReason)
        assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, hashWithMissing.repairReason)
        assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, filesFromMissing.repairReason)
        assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, filesFromPartial.repairReason)
        assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, hashFromForced.repairReason)
        assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, filesFromForced.repairReason)
        assertNull(PackRepairEvidence.create().repairReason)
    }

    @Test
    fun `reason derives from forced reason and lists and keeps the lists`() {
        val evidence =
            PackRepairEvidence.create(
                forcedReason = PackRepairReason.HASH_DOWNLOAD_FAILED,
                hashFailedArtifactFileNames = listOf("x.bin"),
                missingOrInvalidFileNames = listOf("a.bin"),
            )

        assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, evidence.repairReason)
        assertEquals(listOf("x.bin"), evidence.hashFailedArtifactFileNames)
        assertEquals(listOf("a.bin"), evidence.missingOrInvalidFileNames)
        assertTrue(evidence.hasPrimaryHashReason)
    }

    @Test
    fun `derived predicates reflect the reason only`() {
        val reasonOnly =
            PackRepairEvidence.create(forcedReason = PackRepairReason.FILES_MISSING_OR_INVALID)
        val hashReasonOnly =
            PackRepairEvidence.create(forcedReason = PackRepairReason.HASH_DOWNLOAD_FAILED)
        val listOnly =
            PackRepairEvidence.create(
                hashFailedArtifactFileNames = listOf("x.bin"),
                partialArtifactFileNames = listOf("p.bin"),
            )

        assertFalse(reasonOnly.hasPrimaryHashReason)
        assertTrue(hashReasonOnly.hasPrimaryHashReason)
        assertTrue(listOnly.hasPrimaryHashReason)
        assertFalse(PackRepairEvidence.EMPTY.hasPrimaryHashReason)
    }
}
