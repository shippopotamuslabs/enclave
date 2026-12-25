package com.browntowndev.enclave.core.infrastructure.data.security

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ApiKeyManagerTest {
    private lateinit var apiKeyManager: ApiKeyManager
    private lateinit var testScope: CoroutineScope
    private var currentUid: String? = "user-a"

    @BeforeEach
    fun setup() {
        currentUid = "user-a"
        testScope = CoroutineScope(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val dataStore =
            PreferenceDataStoreFactory.create(
                scope = testScope,
                produceFile = { File(context.cacheDir, "test_datastore_${System.nanoTime()}.preferences_pb") },
            )
        apiKeyManager = ApiKeyManager({ prefs }, dataStore, testScope) { currentUid }
    }

    @AfterEach
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun `save and retrieve key by credentialAlias`() {
        assertNull(apiKeyManager.get("my_openai_key"))
        apiKeyManager.save("my_openai_key", "sk-abc123")
        assertEquals("sk-abc123", apiKeyManager.get("my_openai_key"))
    }

    @Test
    fun `delete key by credentialAlias`() {
        apiKeyManager.save("my_openai_key", "sk-abc123")
        apiKeyManager.delete("my_openai_key")
        assertNull(apiKeyManager.get("my_openai_key"))
    }

    @Test
    fun `retrieve key for non-existent alias returns null`() {
        assertNull(apiKeyManager.get("nonexistent_alias"))
    }

    @Test
    fun `overwrite existing key for same alias`() {
        apiKeyManager.save("my_key", "old_key")
        apiKeyManager.save("my_key", "new_key")
        assertEquals("new_key", apiKeyManager.get("my_key"))
    }

    @Test
    fun `ApiKeyManager must use credentialAlias string not numeric ID`() {
        apiKeyManager.save("my_key", "sk-secret")
        assertEquals("sk-secret", apiKeyManager.get("my_key"))
        assertNull(apiKeyManager.get("42"))
    }

    @Test
    fun `has returns true only when alias is stored`() {
        assertFalse(apiKeyManager.has(ApiKeyManager.TAVILY_SEARCH_ALIAS))
        apiKeyManager.save(ApiKeyManager.TAVILY_SEARCH_ALIAS, "tavily-secret")
        assertTrue(apiKeyManager.has(ApiKeyManager.TAVILY_SEARCH_ALIAS))
    }

    @Test
    fun `ENC-557 enrolled search marker save does not queue api_keys sync`() =
        runTest {
            apiKeyManager.save(
                ApiKeyManager.TAVILY_SEARCH_ALIAS,
                com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker.aliasFor("cred-tavily-1"),
            )
            apiKeyManager.claimPending()

            assertEquals(
                "vaulted:cred-tavily-1",
                apiKeyManager.get(ApiKeyManager.TAVILY_SEARCH_ALIAS),
            )
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
        }

    @Test
    fun `ENC-557 legacy raw search key save does not queue api_keys sync`() =
        runTest {
            apiKeyManager.save(ApiKeyManager.EXA_SEARCH_ALIAS, "exa-legacy-raw")
            apiKeyManager.save(ApiKeyManager.X_SEARCH_ALIAS, "x-legacy-raw")
            apiKeyManager.claimPending()

            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
            assertEquals("exa-legacy-raw", apiKeyManager.get(ApiKeyManager.EXA_SEARCH_ALIAS))
        }

    @Test
    fun `ENC-557 vault marker alias and marker value saves do not queue sync`() =
        runTest {
            apiKeyManager.save("vaulted:cred-media-1", "any-value")
            apiKeyManager.save("media-main", "vaulted:cred-media-2")
            apiKeyManager.claimPending()

            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
        }

    @Test
    fun `ENC-1100 CAC password save does not queue sync but stays stored locally`() =
        runTest {
            apiKeyManager.save(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, "cac-secret")
            apiKeyManager.claimPending()

            assertEquals("cac-secret", apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
            assertTrue(apiKeyManager.getClaimedDeleteAliases().isEmpty())
        }

    @Test
    fun `ENC-1100 CAC delete then re-save leaves no claimed delete`() =
        runTest {
            // Clear-then-save (new password, or vault restore into the
            // local store) must cancel the pending delete in the same
            // edit, or the stale delete later claims and wipes the
            // restored local copy on remote echo.
            apiKeyManager.delete(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS)
            apiKeyManager.save(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, "cac-restored")
            apiKeyManager.claimPending()

            assertEquals("cac-restored", apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertFalse(
                apiKeyManager.getClaimedDeleteAliases().contains(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS),
            )
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
        }

    @Test
    fun `ENC-557 delete then exempt re-enroll leaves no claimed delete`() =
        runTest {
            // SettingsRepositoryImpl clear-then-enroll sequence: the clear
            // queues a pending delete; the exempt (marker) save that follows
            // must cancel that delete in the same edit, or the stale delete
            // later claims and wipes the marker on remote echo.
            apiKeyManager.delete(ApiKeyManager.TAVILY_SEARCH_ALIAS)
            apiKeyManager.save(
                ApiKeyManager.TAVILY_SEARCH_ALIAS,
                com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker.aliasFor("cred-tavily-7"),
            )
            apiKeyManager.claimPending()

            assertEquals(
                "vaulted:cred-tavily-7",
                apiKeyManager.get(ApiKeyManager.TAVILY_SEARCH_ALIAS),
            )
            assertFalse(
                apiKeyManager.getClaimedDeleteAliases().contains(ApiKeyManager.TAVILY_SEARCH_ALIAS),
            )
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
        }

    @Test
    fun `ENC-557-Chomp exempt save then device-key save same alias ends pending`() =
        runTest {
            // Pending edits are serialized in launch order: the exempt
            // (marker-value) save clears sync state, then the device-key
            // save re-queues it. The alias must end pending, never lost to
            // an out-of-order clear.
            apiKeyManager.save("media-main", "vaulted:cred-media-1")
            apiKeyManager.save("media-main", "real-device-key")
            apiKeyManager.claimPending()

            assertEquals("real-device-key", apiKeyManager.get("media-main"))
            assertTrue(apiKeyManager.getClaimedSyncAliases().contains("media-main"))
            assertFalse(apiKeyManager.getClaimedDeleteAliases().contains("media-main"))
        }

    @Test
    fun `save blank key clears stored alias`() {
        apiKeyManager.save(ApiKeyManager.TAVILY_SEARCH_ALIAS, "tavily-secret")
        apiKeyManager.save(ApiKeyManager.TAVILY_SEARCH_ALIAS, "   ")

        assertFalse(apiKeyManager.has(ApiKeyManager.TAVILY_SEARCH_ALIAS))
        assertNull(apiKeyManager.get(ApiKeyManager.TAVILY_SEARCH_ALIAS))
    }

    @Test
    fun `blank alias is ignored and not queued`() =
        runTest {
            apiKeyManager.save("   ", "secret")
            apiKeyManager.delete("")
            apiKeyManager.claimPending()

            assertNull(apiKeyManager.get(""))
            assertFalse(apiKeyManager.getClaimedSyncAliases().contains(""))
            assertFalse(apiKeyManager.getClaimedDeleteAliases().contains(""))
        }

    @Test
    fun `aliases are trimmed before storage and pending sync`() =
        runTest {
            apiKeyManager.save("  trimmed_key  ", " secret ")
            apiKeyManager.claimPending()

            assertEquals("secret", apiKeyManager.get("trimmed_key"))
            assertEquals("secret", apiKeyManager.get("  trimmed_key  "))
            assertTrue(apiKeyManager.getClaimedSyncAliases().contains("trimmed_key"))
            assertFalse(apiKeyManager.getClaimedSyncAliases().contains("  trimmed_key  "))
        }

    @Test
    fun `save tracks pending sync`() =
        runTest {
            apiKeyManager.save("new_key", "secret")
            apiKeyManager.claimPending()
            assertTrue(apiKeyManager.getClaimedSyncAliases().contains("new_key"))
            assertFalse(apiKeyManager.getClaimedDeleteAliases().contains("new_key"))
        }

    @Test
    fun `delete tracks pending delete`() =
        runTest {
            apiKeyManager.save("key_to_delete", "secret")
            apiKeyManager.claimPending()
            apiKeyManager.delete("key_to_delete")
            apiKeyManager.claimPending()

            assertFalse(apiKeyManager.getClaimedSyncAliases().contains("key_to_delete"))
            assertTrue(apiKeyManager.getClaimedDeleteAliases().contains("key_to_delete"))
        }

    @Test
    fun `clearClaimedSync removes alias from set`() =
        runTest {
            apiKeyManager.save("key1", "secret")
            apiKeyManager.save("key2", "secret")
            apiKeyManager.claimPending()

            apiKeyManager.clearClaimedSync(listOf("key1"))

            val claimed = apiKeyManager.getClaimedSyncAliases()
            assertFalse(claimed.contains("key1"))
            assertTrue(claimed.contains("key2"))
        }

    @Test
    fun `save records origin uid and clearAll wipes all entries without enqueueing deletes`() =
        runTest {
            apiKeyManager.save("api-openai", "sk-openai")
            apiKeyManager.save(ApiKeyManager.TAVILY_SEARCH_ALIAS, "tavily-key")
            assertEquals("user-a", apiKeyManager.getPendingOriginUid())

            apiKeyManager.clearAll()
            apiKeyManager.claimPending()

            assertNull(apiKeyManager.get("api-openai"))
            assertNull(apiKeyManager.get(ApiKeyManager.TAVILY_SEARCH_ALIAS))
            assertNull(apiKeyManager.getPendingOriginUid())
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
            assertTrue(apiKeyManager.getClaimedDeleteAliases().isEmpty())
        }
}
