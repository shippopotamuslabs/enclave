package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class CacEnvironmentDraftTest {
    @Test
    fun `valid draft returns no validation errors`() {
        val draft =
            CacEnvironmentDraft(
                name = "enclave-dev",
                repoSlug = "shippopotamuslabs/enclave",
                computeSpec = CacComputeSpec.Medium,
                setupScript = "#!/usr/bin/env bash\necho ok",
            )
        assertTrue(validateEnvironmentDraft(draft).isEmpty())
    }

    @Test
    fun `normalized trims name and repoSlug`() {
        val draft =
            CacEnvironmentDraft(
                name = "  enclave-dev  ",
                repoSlug = "  shippopotamuslabs/enclave  ",
                computeSpec = CacComputeSpec.Small,
                setupScript = "echo ok",
            ).normalized()
        assertEquals("enclave-dev", draft.name)
        assertEquals("shippopotamuslabs/enclave", draft.repoSlug)
    }

    @Test
    fun `blank name and setup script are rejected`() {
        val draft =
            CacEnvironmentDraft(
                name = "   ",
                repoSlug = "owner/repo",
                setupScript = "",
            )
        assertEquals(
            listOf(
                CacEnvironmentValidationError.BLANK_NAME,
                CacEnvironmentValidationError.BLANK_SETUP_SCRIPT,
            ),
            validateEnvironmentDraft(draft),
        )
    }

    @Test
    fun `dot-segment and malformed repo slugs are rejected`() {
        val invalidSlugs = listOf("../..", "a/..", "./repo", "owner/-repo", "owner/repo.", "no-slash", "")
        invalidSlugs.forEach { slug ->
            val draft =
                CacEnvironmentDraft(
                    name = "env",
                    repoSlug = slug,
                    setupScript = "echo ok",
                )
            assertEquals(
                listOf(CacEnvironmentValidationError.INVALID_REPO_SLUG),
                validateEnvironmentDraft(draft),
                "Expected INVALID_REPO_SLUG for '$slug'",
            )
        }
    }

    @Test
    fun `custom compute spec rejects non-positive vcpu`() {
        assertThrows<IllegalArgumentException> { CacComputeSpec.Custom(vcpu = 0, ramGb = 4) }
    }

    @Test
    fun `custom compute spec rejects non-positive ram`() {
        assertThrows<IllegalArgumentException> { CacComputeSpec.Custom(vcpu = 2, ramGb = 0) }
    }
}
