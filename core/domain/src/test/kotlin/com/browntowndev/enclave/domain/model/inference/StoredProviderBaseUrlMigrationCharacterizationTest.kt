package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization tests for ENC-788 slice 1.
 *
 * These pin the exact stored-URL migration behavior that the Z.ai and DeepSeek
 * credential composables performed in a `LaunchedEffect` before the migration
 * moved into [StoredProviderBaseUrlMigration] (applied by the asset mapper).
 * Expectations were derived from the pre-move `ZaiEndpoint` /
 * `DeepSeekEndpoint.storedUrlNeedsMigration` + `resolveEndpoint` semantics,
 * including the edge cases the existing suite was silent on (blank strings,
 * trailing slashes, surrounding whitespace).
 */
@Tag("characterization")
class StoredProviderBaseUrlMigrationCharacterizationTest {
    @Test
    fun `zai legacy anthropic url migrates to public`() {
        assertEquals(
            ZaiEndpoint.PUBLIC.baseUrl,
            StoredProviderBaseUrlMigration.migrate(
                ApiProvider.ZAI,
                ZaiEndpoint.LEGACY_ANTHROPIC_COMPAT_BASE_URL,
            ),
        )
    }

    @Test
    fun `zai unknown custom url migrates to public`() {
        assertEquals(
            ZaiEndpoint.PUBLIC.baseUrl,
            StoredProviderBaseUrlMigration.migrate(ApiProvider.ZAI, "https://custom.z.ai/v1"),
        )
    }

    @Test
    fun `zai blank url migrates to public`() {
        assertEquals(
            ZaiEndpoint.PUBLIC.baseUrl,
            StoredProviderBaseUrlMigration.migrate(ApiProvider.ZAI, ""),
        )
    }

    @Test
    fun `zai preset urls are preserved verbatim including trailing slash`() {
        assertEquals(
            ZaiEndpoint.PUBLIC.baseUrl,
            StoredProviderBaseUrlMigration.migrate(ApiProvider.ZAI, ZaiEndpoint.PUBLIC.baseUrl),
        )
        assertEquals(
            ZaiEndpoint.CODING.baseUrl,
            StoredProviderBaseUrlMigration.migrate(ApiProvider.ZAI, ZaiEndpoint.CODING.baseUrl),
        )
        val codingWithSlash = ZaiEndpoint.CODING.baseUrl + "/"
        assertEquals(
            codingWithSlash,
            StoredProviderBaseUrlMigration.migrate(ApiProvider.ZAI, codingWithSlash),
        )
    }

    @Test
    fun `zai null url stays null so caller default applies`() {
        assertNull(StoredProviderBaseUrlMigration.migrate(ApiProvider.ZAI, null))
    }

    @Test
    fun `deepseek non official url migrates to official`() {
        assertEquals(
            DeepSeekEndpoint.OFFICIAL.baseUrl,
            StoredProviderBaseUrlMigration.migrate(ApiProvider.DEEPSEEK, "https://proxy.example/v1"),
        )
    }

    @Test
    fun `deepseek blank url migrates to official`() {
        assertEquals(
            DeepSeekEndpoint.OFFICIAL.baseUrl,
            StoredProviderBaseUrlMigration.migrate(ApiProvider.DEEPSEEK, ""),
        )
    }

    @Test
    fun `deepseek official url is preserved verbatim including trailing slash`() {
        assertEquals(
            DeepSeekEndpoint.OFFICIAL.baseUrl,
            StoredProviderBaseUrlMigration.migrate(
                ApiProvider.DEEPSEEK,
                DeepSeekEndpoint.OFFICIAL.baseUrl,
            ),
        )
        val officialWithSlash = DeepSeekEndpoint.OFFICIAL.baseUrl + "/"
        assertEquals(
            officialWithSlash,
            StoredProviderBaseUrlMigration.migrate(ApiProvider.DEEPSEEK, officialWithSlash),
        )
    }

    @Test
    fun `deepseek null url stays null so caller default applies`() {
        assertNull(StoredProviderBaseUrlMigration.migrate(ApiProvider.DEEPSEEK, null))
    }

    @Test
    fun `other providers are never migrated`() {
        assertEquals(
            "https://api.openai.com/v1",
            StoredProviderBaseUrlMigration.migrate(ApiProvider.OPENAI, "https://api.openai.com/v1"),
        )
        assertEquals(
            "https://anything.example",
            StoredProviderBaseUrlMigration.migrate(ApiProvider.ANTHROPIC, "https://anything.example"),
        )
        assertNull(StoredProviderBaseUrlMigration.migrate(ApiProvider.OPENAI, null))
    }
}
