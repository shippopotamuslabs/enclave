package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CacEnvironmentDraftTest {
    private val validDraft =
        CacEnvironmentDraft(
            name = "node-ts",
            repoSlug = "shippopotamuslabs/enclave",
            setupScript = "npm ci",
            computeSize = CacComputeSize.MEDIUM,
        )

    @Test
    fun `valid draft returns null error`() {
        assertNull(validateEnvironmentDraft(validDraft))
    }

    @Test
    fun `blank name returns BLANK_NAME`() {
        assertEquals(
            CacEnvironmentDraftError.BLANK_NAME,
            validateEnvironmentDraft(validDraft.copy(name = "   ")),
        )
    }

    @Test
    fun `malformed repo slug returns INVALID_REPO_SLUG`() {
        assertEquals(
            CacEnvironmentDraftError.INVALID_REPO_SLUG,
            validateEnvironmentDraft(validDraft.copy(repoSlug = "just-a-name")),
        )
    }

    @Test
    fun `blank setup script returns BLANK_SCRIPT`() {
        assertEquals(
            CacEnvironmentDraftError.BLANK_SCRIPT,
            validateEnvironmentDraft(validDraft.copy(setupScript = "")),
        )
    }

    @Test
    fun `custom compute size requires positive cpu and ram`() {
        assertEquals(
            CacEnvironmentDraftError.INVALID_CUSTOM_COMPUTE,
            validateEnvironmentDraft(
                validDraft.copy(computeSize = CacComputeSize.CUSTOM, customCpu = 0, customRamGb = 8),
            ),
        )
        assertNull(
            validateEnvironmentDraft(
                validDraft.copy(computeSize = CacComputeSize.CUSTOM, customCpu = 4, customRamGb = 12),
            ),
        )
    }
}
