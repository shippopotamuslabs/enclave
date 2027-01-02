package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.settings.SearchProvider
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
        val creds =
            credentials(
                alias = ByokVaultCredentialMarker.aliasFor("cred-42"),
                encryptedKey = byteArrayOf(9),
            )
        assertFalse(creds.isByokVaulted)
    }

    // ENC-568: the single search-presence derivation.
    @Test
    fun `search presence is present exactly when the stored value is a vault marker`() {
        val enrolled = byokSearchPresence(ByokVaultCredentialMarker.aliasFor("cred-42"))
        assertTrue(enrolled.isPresent)
        assertEquals("cred-42", enrolled.vaultCredentialId)
    }

    @Test
    fun `search presence is absent for missing blank and legacy device values`() {
        assertFalse(byokSearchPresence(null).isPresent)
        assertFalse(byokSearchPresence("").isPresent)
        assertFalse(byokSearchPresence("vaulted:").isPresent)
        assertFalse(byokSearchPresence("legacy-device-key").isPresent)
        assertNull(byokSearchPresence("legacy-device-key").vaultCredentialId)
    }

    @Test
    fun `blank vault id does not read as vaulted`() {
        assertNull(ByokVaultCredentialMarker.vaultCredentialIdFromAlias("vaulted:"))
        assertNull(ByokVaultCredentialMarker.vaultCredentialIdFromAlias("api-x"))
    }

    @Test
    fun `provider vault ids cover the server matrix including fal media`() {
        assertEquals("openai", ApiProvider.OPENAI.byokVaultProviderId)
        assertEquals("anthropic", ApiProvider.ANTHROPIC.byokVaultProviderId)
        assertEquals("google", ApiProvider.GOOGLE.byokVaultProviderId)
        assertEquals("openrouter", ApiProvider.OPENROUTER.byokVaultProviderId)
        assertEquals("xai", ApiProvider.XAI.byokVaultProviderId)
        assertEquals("zai", ApiProvider.ZAI.byokVaultProviderId)
        assertEquals("deepseek", ApiProvider.DEEPSEEK.byokVaultProviderId)
        assertEquals("fal", ApiProvider.FAL.byokVaultProviderId)
        assertNull(ApiProvider.PROVIDED.byokVaultProviderId)
    }

    @Test
    fun `proxy eligibility needs vaulted row and proxy-chat provider`() {
        val vaultedOpenAi = credentials(alias = ByokVaultCredentialMarker.aliasFor("cred-1"))
        assertTrue(vaultedOpenAi.isByokVaultProxyEligible)

        val vaultedAnthropic =
            credentials(
                alias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                provider = ApiProvider.ANTHROPIC,
            )
        assertTrue(vaultedAnthropic.isByokVaultProxyEligible)

        val vaultedGoogle =
            credentials(
                alias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                provider = ApiProvider.GOOGLE,
            )
        assertTrue(vaultedGoogle.isByokVaultProxyEligible)

        val vaultedFal =
            credentials(
                alias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                provider = ApiProvider.FAL,
            )
        assertFalse(vaultedFal.isByokVaultProxyEligible)

        // Alias-plus-local-key rows are never eligible: the device blob
        // means the row is not vaulted at all.
        val aliasWithLocalKey =
            credentials(
                alias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                encryptedKey = byteArrayOf(7),
            )
        assertFalse(aliasWithLocalKey.isByokVaultProxyEligible)

        val plainDeviceKey = credentials(alias = "api-x", encryptedKey = byteArrayOf(7))
        assertFalse(plainDeviceKey.isByokVaultProxyEligible)
    }

    @Test
    fun `server id reverse lookup resolves vault providers and rejects the rest`() {
        assertEquals(ApiProvider.OPENAI, apiProviderForByokVaultServerId("openai"))
        assertEquals(ApiProvider.ANTHROPIC, apiProviderForByokVaultServerId("anthropic"))
        assertEquals(ApiProvider.DEEPSEEK, apiProviderForByokVaultServerId("deepseek"))
        assertEquals(ApiProvider.FAL, apiProviderForByokVaultServerId("fal"))
        assertNull(apiProviderForByokVaultServerId("no-such-provider"))
        assertNull(apiProviderForByokVaultServerId(null))
        assertNull(apiProviderForByokVaultServerId(""))
    }

    @Test
    fun `every chat provider supports vault proxy chat through the gateway`() {
        assertTrue(ApiProvider.ANTHROPIC.supportsByokVaultProxyChat)
        assertTrue(ApiProvider.OPENAI.supportsByokVaultProxyChat)
        assertTrue(ApiProvider.OPENROUTER.supportsByokVaultProxyChat)
        assertTrue(ApiProvider.XAI.supportsByokVaultProxyChat)
        assertTrue(ApiProvider.GOOGLE.supportsByokVaultProxyChat)
        assertTrue(ApiProvider.ZAI.supportsByokVaultProxyChat)
        assertTrue(ApiProvider.DEEPSEEK.supportsByokVaultProxyChat)
        assertFalse(ApiProvider.FAL.supportsByokVaultProxyChat)
        assertFalse(ApiProvider.PROVIDED.supportsByokVaultProxyChat)
    }

    @Test
    fun `search vault providers carry the server search ids`() {
        assertEquals("tavily", SearchProvider.TAVILY.byokVaultSearchProvider.serverId)
        assertEquals("exa", SearchProvider.EXA.byokVaultSearchProvider.serverId)
        assertEquals("xai-x", ByokSearchVaultProvider.X.serverId)
        assertEquals(ByokSearchVaultProvider.TAVILY, byokSearchVaultProviderForServerId("tavily"))
        assertEquals(ByokSearchVaultProvider.EXA, byokSearchVaultProviderForServerId("exa"))
        assertEquals(ByokSearchVaultProvider.X, byokSearchVaultProviderForServerId("xai-x"))
        assertNull(byokSearchVaultProviderForServerId("openai"))
        assertNull(byokSearchVaultProviderForServerId(null))
        // Chat reverse lookup still rejects search ids: no ApiProvider row.
        assertNull(apiProviderForByokVaultServerId("tavily"))
        assertNull(apiProviderForByokVaultServerId("xai-x"))
    }

    @Test
    fun `stt vault derivation needs a meta-provider vaulted row`() {
        // No ApiProvider maps to the relay's STT server id (the META
        // enum entry was dropped in ENC-1168 review: no picker can
        // create a Meta row), so every row shape resolves to the
        // Provided branch (null) until speech enrollment exists.
        assertNull(sttVaultCredentialId(emptyList()))
        assertNull(
            sttVaultCredentialId(
                listOf(
                    credentials(alias = ByokVaultCredentialMarker.aliasFor("cred-1")),
                    credentials(
                        alias = ByokVaultCredentialMarker.aliasFor("cred-2"),
                        provider = ApiProvider.XAI,
                    ),
                    credentials(alias = "api-local-1", encryptedKey = byteArrayOf(1)),
                ),
            ),
        )
        val vaultedOpenAi = credentials(alias = ByokVaultCredentialMarker.aliasFor("cred-1"))
        assertFalse(vaultedOpenAi.isByokVaultSttEligible)
        assertEquals("meta", BYOK_STT_VAULT_PROVIDER_ID)
        assertNull(apiProviderForByokVaultServerId(BYOK_STT_VAULT_PROVIDER_ID))
        assertNull(apiProviderForByokVaultServerId("meta"))
    }

    @Test
    fun `normalizeVaultBaseUrl strips openai suffixes and sets the mode`() {
        val responses =
            normalizeVaultBaseUrl(
                ApiProvider.OPENAI,
                "https://proxy.example.test/v1/responses/",
                OpenAiApiMode.CHAT_COMPLETIONS,
            )
        assertEquals("https://proxy.example.test/v1", responses.baseUrl)
        assertEquals(OpenAiApiMode.RESPONSES, responses.openaiApiMode)

        val chat =
            normalizeVaultBaseUrl(
                ApiProvider.OPENAI,
                "https://proxy.example.test/v1/chat/completions",
                OpenAiApiMode.RESPONSES,
            )
        assertEquals("https://proxy.example.test/v1", chat.baseUrl)
        assertEquals(OpenAiApiMode.CHAT_COMPLETIONS, chat.openaiApiMode)

        // Idempotent: normalizing the result changes nothing.
        val again = normalizeVaultBaseUrl(ApiProvider.OPENAI, responses.baseUrl, responses.openaiApiMode)
        assertEquals(responses, again)
    }

    @Test
    fun `normalizeVaultBaseUrl keeps suffixes for non-openai providers`() {
        val result =
            normalizeVaultBaseUrl(
                ApiProvider.ANTHROPIC,
                "https://proxy.example.test/v1/responses/",
                OpenAiApiMode.CHAT_COMPLETIONS,
            )
        assertEquals("https://proxy.example.test/v1/responses", result.baseUrl)
        assertEquals(OpenAiApiMode.CHAT_COMPLETIONS, result.openaiApiMode)
        assertNull(normalizeVaultBaseUrl(ApiProvider.OPENAI, " ", null).baseUrl)
    }

    @Test
    fun `isValidOptionalHttpsBaseUrl requires an https scheme and a host`() {
        assertTrue(isValidOptionalHttpsBaseUrl(null))
        assertTrue(isValidOptionalHttpsBaseUrl(""))
        assertTrue(isValidOptionalHttpsBaseUrl("https://host.example.test/v1"))
        assertTrue(isValidOptionalHttpsBaseUrl("HTTPS://host.example.test/v1"))
        assertFalse(isValidOptionalHttpsBaseUrl("https://"))
        assertFalse(isValidOptionalHttpsBaseUrl("https:///v1"))
        assertFalse(isValidOptionalHttpsBaseUrl("http://host.example.test/v1"))
        assertFalse(isValidOptionalHttpsBaseUrl("https://ho st.example.test/v1"))
    }

    @Test
    fun `search vault eligibility is the marker check, independent of chat providers`() {
        assertTrue(isByokVaultSearchEligible("cred-1"))
        assertFalse(isByokVaultSearchEligible(null))
        assertFalse(isByokVaultSearchEligible(""))
        assertFalse(isByokVaultSearchEligible("  "))
    }
}
