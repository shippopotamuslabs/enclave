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
    fun `leading-dot and trailing-char repo slugs are accepted`() {
        val validSlugs = listOf("owner/.github", "owner/repo.", "owner/repo-", "owner/repo_", "owner/-repo")
        validSlugs.forEach { slug ->
            val draft =
                CacEnvironmentDraft(
                    name = "env",
                    repoSlug = slug,
                    setupScript = "echo ok",
                )
            assertTrue(validateEnvironmentDraft(draft).isEmpty(), "Expected valid slug '$slug'")
        }
    }

    @Test
    fun `dot-segment and malformed repo slugs are rejected`() {
        val invalidSlugs = listOf("../..", "a/..", "./repo", "no-slash", "", "owner/.", "owner/..", "owner/a..b", "/repo", "owner/", "a/b/c")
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
    fun `derived environment names cover slug shapes`() {
        assertEquals("owner-name", deriveEnvironmentName("owner/name"))
        assertEquals("owner-my.repo", deriveEnvironmentName("owner/my.repo"))
        assertEquals("owner", deriveEnvironmentName("owner/.."))
        assertEquals("owner-weird--name", deriveEnvironmentName("owner/weird\$\$name"))
        assertEquals("repo", deriveEnvironmentName(""))
        assertEquals("default-repo", deriveEnvironmentName("default"))
        assertEquals("owner-default", deriveEnvironmentName("owner/default"))

        val long = deriveEnvironmentName("owner/" + "a".repeat(70))
        assertEquals(64, long.length)
        assertTrue(long.startsWith("owner-"))
    }

    @Test
    fun `derived environment names strip leading dots and collapse dot-dot`() {
        assertEquals("github-repo", deriveEnvironmentName(".github/repo"))
        assertEquals("owner-.github", deriveEnvironmentName("owner/.github"))
        assertEquals("foo", deriveEnvironmentName("../foo"))
        assertEquals("owner-a.b", deriveEnvironmentName("owner/a..b"))
        assertEquals("Owner-Name", deriveEnvironmentName("Owner/Name"))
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
