package com.browntowndev.enclave.domain.model.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ModelPackCompletenessTest {
    @Test
    fun `unverifiedMembers, missingFileNames, localInstallZipShas, and membersNeedingDownload enforce domain rules`() {
        val pack =
            ModelPack(
                packId = "test-pack",
                displayName = "Test Pack",
                slot = com.browntowndev.enclave.domain.model.inference.ModelType.IMAGE_GENERATION,
                members =
                    listOf(
                        ModelPackMember(ModelPackRole.DIFFUSION, ModelPackTestFixtures.diffusionAsset()),
                        ModelPackMember(ModelPackRole.VAE, ModelPackTestFixtures.vaeAsset()),
                    ),
            )
        val members =
            listOf(
                ModelPackMemberStatus(
                    role = ModelPackRole.DIFFUSION,
                    fileName = pack.members[0].asset.metadata.localFileName,
                    isVerifiedOnDisk = true,
                ),
                ModelPackMemberStatus(
                    role = ModelPackRole.VAE,
                    fileName = pack.members[1].asset.metadata.localFileName,
                    isVerifiedOnDisk = false,
                    isSourceZipPresentOnDisk = true,
                    sourceZipSha256 = "zip-sha-1",
                ),
            )
        val completeness =
            ModelPackCompleteness(
                packId = pack.packId,
                installedCount = 1,
                totalCount = 2,
                isComplete = false,
                members = members,
            )

        assertEquals(listOf(members[1]), completeness.unverifiedMembers)
        assertEquals(setOf(pack.members[1].asset.metadata.localFileName), completeness.missingFileNames)
        assertEquals(listOf("zip-sha-1"), completeness.localInstallZipShas)
        assertEquals(PackPresenceState.ZIP_READY_TO_INSTALL, completeness.presenceState)
        assertEquals(listOf(pack.members[1]), pack.membersNeedingDownload(completeness.missingFileNames))
    }
}
