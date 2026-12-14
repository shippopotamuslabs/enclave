package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModelPackTest {
    @Test
    fun `diffusionMemberSha256 returns the diffusion sha or null`() {
        val withDiffusion =
            packWith(
                ModelPackMember(ModelPackRole.DIFFUSION, ModelPackTestFixtures.diffusionAsset()),
                ModelPackMember(ModelPackRole.VAE, ModelPackTestFixtures.vaeAsset()),
            )
        assertEquals(ModelPackRole.DIFFUSION, withDiffusion.diffusionMember()?.role)
        assertEquals(ModelPackTestFixtures.DIFFUSION_SHA, withDiffusion.diffusionMember()?.asset?.metadata?.sha256)
        assertEquals(ModelPackTestFixtures.DIFFUSION_SHA, withDiffusion.diffusionMemberSha256())

        val withoutDiffusion =
            packWith(ModelPackMember(ModelPackRole.VAE, ModelPackTestFixtures.vaeAsset()))
        assertNull(withoutDiffusion.diffusionMember())
        assertNull(withoutDiffusion.diffusionMemberSha256())
    }

    @Test
    fun `areUtilityRegistryEntriesAbsent follows the registration predicate`() {
        val withUtility =
            packWith(
                ModelPackMember(ModelPackRole.DIFFUSION, ModelPackTestFixtures.diffusionAsset()),
                ModelPackMember(ModelPackRole.VAE, ModelPackTestFixtures.vaeAsset()),
            )
        assertFalse(withUtility.areUtilityRegistryEntriesAbsent { true })
        assertTrue(withUtility.areUtilityRegistryEntriesAbsent { false })

        val diffusionOnly =
            packWith(ModelPackMember(ModelPackRole.DIFFUSION, ModelPackTestFixtures.diffusionAsset()))
        assertFalse(diffusionOnly.areUtilityRegistryEntriesAbsent { false })

        val typelessUtility =
            packWith(
                ModelPackMember(ModelPackRole.TEXT_ENCODER, ModelPackTestFixtures.standaloneOptionalAsset()),
            )
        assertTrue(typelessUtility.areUtilityRegistryEntriesAbsent { true })
    }

    @Test
    fun `hasMemberShaIn matches lowercased member shas`() {
        val pack =
            packWith(
                ModelPackMember(ModelPackRole.DIFFUSION, ModelPackTestFixtures.diffusionAsset()),
                ModelPackMember(ModelPackRole.VAE, ModelPackTestFixtures.vaeAsset()),
            )

        assertTrue(pack.hasMemberShaIn(setOf(ModelPackTestFixtures.DIFFUSION_SHA.lowercase())))
        assertFalse(pack.hasMemberShaIn(setOf("unknown-sha")))
        assertFalse(pack.hasMemberShaIn(emptySet()))
    }

    private fun packWith(vararg members: ModelPackMember): ModelPack =
        ModelPack(
            packId = "test-pack",
            displayName = "Test Pack",
            slot = ModelType.IMAGE_GENERATION,
            members = members.toList(),
        )
}
