package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ByokVaultCredentialTest {
    private fun credentials(
        alias: String,
        encryptedKey: ByteArray? = null,
        provider: ApiProvider = ApiProvider.OPENAI,
    ) = ApiCredentials(
        id = ApiCredentialsId("local-1"),
        displayName = "Main",
        provider = provider,
        credentialAlias = alias,
        encryptedApiKey = encryptedKey,
    )

    @Test
    fun `vaulted alias marker round-trips the vault id`() {
        val creds = credentials(alias = ByokVaultCredentialMarker.aliasFor("cred-42"))
        assertEquals("cred-42", creds.byokVaultCredentialId)
        assertTrue(creds.isByokVaulted)
    }

    @Test
    fun `device-key credential is not vaulted`() {
        val creds = credentials(alias = "api-local-1", encryptedKey = byteArrayOf(1, 2, 3))
        assertNull(creds.byokVaultCredentialId)
        assertFalse(creds.isByokVaulted)
    }

    @Test
    fun `vault alias with a device key blob is not vaulted`() {
        val creds = credentials(
            alias = ByokVaultCredentialMarker.aliasFor("cred-42"),
            encryptedKey = byteArrayOf(9),
        )
        assertFalse(creds.isByokVaulted)
    }

    @Test
    fun `blank vault id does not read as vaulted`() {
        assertNull(ByokVaultCredentialMarker.vaultCredentialIdFromAlias("vaulted:"))
        assertNull(ByokVaultCredentialMarker.vaultCredentialIdFromAlias("api-x"))
    }

    @Test
    fun `provider vault ids cover the server matrix and exclude fal`() {
        assertEquals("openai", ApiProvider.OPENAI.byokVaultProviderId)
        assertEquals("anthropic", ApiProvider.ANTHROPIC.byokVaultProviderId)
        assertEquals("google", ApiProvider.GOOGLE.byokVaultProviderId)
        assertEquals("openrouter", ApiProvider.OPENROUTER.byokVaultProviderId)
        assertEquals("xai", ApiProvider.XAI.byokVaultProviderId)
        assertEquals("zai", ApiProvider.ZAI.byokVaultProviderId)
        assertEquals("deepseek", ApiProvider.DEEPSEEK.byokVaultProviderId)
        assertNull(ApiProvider.FAL.byokVaultProviderId)
        assertNull(ApiProvider.PROVIDED.byokVaultProviderId)
    }

    @Test
    fun `only OpenAI-compatible providers support vault proxy chat today`() {
        assertTrue(ApiProvider.OPENAI.supportsByokVaultProxyChat)
        assertTrue(ApiProvider.DEEPSEEK.supportsByokVaultProxyChat)
        assertFalse(ApiProvider.ANTHROPIC.supportsByokVaultProxyChat)
        assertFalse(ApiProvider.GOOGLE.supportsByokVaultProxyChat)
        assertFalse(ApiProvider.FAL.supportsByokVaultProxyChat)
        assertFalse(ApiProvider.PROVIDED.supportsByokVaultProxyChat)
    }
}
