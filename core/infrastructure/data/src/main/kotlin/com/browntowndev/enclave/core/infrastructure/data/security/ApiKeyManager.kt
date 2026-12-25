package com.browntowndev.enclave.core.infrastructure.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.datastore.preferences.core.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

// ENC-943 (TooManyFunctions, 18 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
// ENC-780: sanctioned per the rule's contract record - singleton's default syncScope is a long-lived SupervisorJob scope
// owned by the manager (callers may inject a different scope in tests).
open class ApiKeyManager
    @VisibleForTesting
    internal constructor(
        private val prefsProvider: () -> SharedPreferences,
        private val dataStore: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
        private val syncScope: CoroutineScope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO),
        private val userIdProvider: () -> String? = { null },
    ) {
        companion object {
            const val TAVILY_SEARCH_ALIAS = "tavily_web_search"
            const val EXA_SEARCH_ALIAS = "exa_web_search"
            const val X_SEARCH_ALIAS = "x_search"
            const val CAC_MCP_PASSWORD_ALIAS = "cac_mcp_password"

            private val PENDING_SYNC_KEY =
                androidx.datastore.preferences.core
                    .stringSetPreferencesKey("byok_api_keys_pending_sync")
            private val PENDING_DELETE_KEY =
                androidx.datastore.preferences.core
                    .stringSetPreferencesKey("byok_api_keys_pending_delete")
            private val CLAIMED_SYNC_KEY =
                androidx.datastore.preferences.core
                    .stringSetPreferencesKey("byok_api_keys_claimed_sync")
            private val CLAIMED_DELETE_KEY =
                androidx.datastore.preferences.core
                    .stringSetPreferencesKey("byok_api_keys_claimed_delete")
            private val ORIGIN_UID_KEY =
                androidx.datastore.preferences.core
                    .stringPreferencesKey("byok_api_keys_origin_uid")
        }

        @Inject
        constructor(
            @ApplicationContext context: Context,
            dataStore: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
            userIdProvider: () -> String?,
        ) : this({
            EncryptedSharedPreferences.create(
                context,
                "byok_api_keys",
                MasterKey
                    .Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }, dataStore, userIdProvider = userIdProvider)

        private val prefs: SharedPreferences by lazy { prefsProvider() }

        fun save(
            credentialAlias: String,
            apiKey: String,
        ) {
            val normalizedAlias = normalizedAlias(credentialAlias) ?: return
            val normalizedKey = apiKey.trim()
            if (normalizedKey.isEmpty()) {
                delete(normalizedAlias)
                return
            }
            prefs.edit().putString(normalizedAlias, normalizedKey).commit()
            if (isEnrolledApiKeySyncExempt(normalizedAlias, normalizedKey)) {
                // ENC-557/ENC-1100: sync-exempt values (search aliases, the CAC
                // password alias, vault-marker aliases, and marker values) are
                // local-only; they must never enter the api_keys sync queue.
                clearPendingSync(normalizedAlias)
                return
            }
            markPendingSync(normalizedAlias)
        }

        open fun get(credentialAlias: String): String? = normalizedAlias(credentialAlias)?.let { prefs.getString(it, null) }

        fun has(credentialAlias: String): Boolean = !get(credentialAlias).isNullOrBlank()

        fun delete(credentialAlias: String) {
            val normalizedAlias = normalizedAlias(credentialAlias) ?: return
            prefs.edit().remove(normalizedAlias).commit()
            markPendingDelete(normalizedAlias)
        }

        private fun normalizedAlias(alias: String): String? = alias.trim().takeIf { it.isNotEmpty() }

        // ENC-557/Chomp: pending-state edits launch fire-and-forget; on a
        // multi-thread dispatcher two launches can reach the DataStore out
        // of save() order and resurrect a stale queue entry (e.g. an exempt
        // save followed by a device-key save ending un-pending). Each edit
        // joins its predecessor job (captured synchronously at save() time,
        // so chain order is call order on any dispatcher) and holds the
        // mutex while editing, making the edits run sequentially in save
        // order. A confined-dispatcher view was rejected: test dispatchers
        // throw on limitedParallelism dispatch.
        private val pendingEditMutex = Mutex()
        private val pendingEditChainLock = Any()
        private var lastPendingEditJob: Job? = null

        private fun launchPendingEdit(block: suspend () -> Unit) {
            synchronized(pendingEditChainLock) {
                val predecessor = lastPendingEditJob
                lastPendingEditJob =
                    syncScope.launch {
                        predecessor?.join()
                        pendingEditMutex.withLock { block() }
                    }
            }
        }

        private fun markPendingSync(alias: String) {
            val originUid = userIdProvider()?.takeIf { it.isNotBlank() }
            launchPendingEdit {
                dataStore.edit { preferences ->
                    val current = preferences[PENDING_SYNC_KEY] ?: emptySet()
                    preferences[PENDING_SYNC_KEY] = current + alias
                    // Remove from pending delete and claimed keys if it was there
                    val currentDelete = preferences[PENDING_DELETE_KEY] ?: emptySet()
                    preferences[PENDING_DELETE_KEY] = currentDelete - alias

                    val claimedSync = preferences[CLAIMED_SYNC_KEY] ?: emptySet()
                    preferences[CLAIMED_SYNC_KEY] = claimedSync - alias
                    val claimedDelete = preferences[CLAIMED_DELETE_KEY] ?: emptySet()
                    preferences[CLAIMED_DELETE_KEY] = claimedDelete - alias
                    if (originUid != null) {
                        preferences[ORIGIN_UID_KEY] = originUid
                    }
                }
            }
        }

        private fun clearPendingSync(alias: String) {
            // ENC-557/Chomp: mirror markPendingSync — an exempt save after a
            // clear (delete-then-re-enroll) must also drop the alias from
            // the delete queues in the same edit, or the stale pending
            // delete later claims and wipes the re-enrolled marker on echo.
            launchPendingEdit {
                dataStore.edit { preferences ->
                    val pendingSync = preferences[PENDING_SYNC_KEY] ?: emptySet()
                    preferences[PENDING_SYNC_KEY] = pendingSync - alias
                    val currentDelete = preferences[PENDING_DELETE_KEY] ?: emptySet()
                    preferences[PENDING_DELETE_KEY] = currentDelete - alias
                    val claimedSync = preferences[CLAIMED_SYNC_KEY] ?: emptySet()
                    preferences[CLAIMED_SYNC_KEY] = claimedSync - alias
                    val claimedDelete = preferences[CLAIMED_DELETE_KEY] ?: emptySet()
                    preferences[CLAIMED_DELETE_KEY] = claimedDelete - alias
                    clearOriginUidIfEmpty(preferences)
                }
            }
        }

        private fun markPendingDelete(alias: String) {
            val originUid = userIdProvider()?.takeIf { it.isNotBlank() }
            launchPendingEdit {
                dataStore.edit { preferences ->
                    val current = preferences[PENDING_DELETE_KEY] ?: emptySet()
                    preferences[PENDING_DELETE_KEY] = current + alias
                    // Remove from pending sync and claimed keys if it was there
                    val currentSync = preferences[PENDING_SYNC_KEY] ?: emptySet()
                    preferences[PENDING_SYNC_KEY] = currentSync - alias

                    val claimedSync = preferences[CLAIMED_SYNC_KEY] ?: emptySet()
                    preferences[CLAIMED_SYNC_KEY] = claimedSync - alias
                    val claimedDelete = preferences[CLAIMED_DELETE_KEY] ?: emptySet()
                    preferences[CLAIMED_DELETE_KEY] = claimedDelete - alias
                    if (originUid != null) {
                        preferences[ORIGIN_UID_KEY] = originUid
                    }
                }
            }
        }

        suspend fun claimPending() {
            dataStore.edit { preferences ->
                val pendingSync = preferences[PENDING_SYNC_KEY] ?: emptySet()
                val pendingDelete = preferences[PENDING_DELETE_KEY] ?: emptySet()

                val claimedSync = preferences[CLAIMED_SYNC_KEY] ?: emptySet()
                val claimedDelete = preferences[CLAIMED_DELETE_KEY] ?: emptySet()

                preferences[CLAIMED_SYNC_KEY] = claimedSync + pendingSync
                preferences[CLAIMED_DELETE_KEY] = claimedDelete + pendingDelete

                preferences[PENDING_SYNC_KEY] = emptySet()
                preferences[PENDING_DELETE_KEY] = emptySet()
            }
        }

        open suspend fun getClaimedSyncAliases(): Set<String> = dataStore.data.first()[CLAIMED_SYNC_KEY] ?: emptySet()

        open suspend fun getClaimedDeleteAliases(): Set<String> = dataStore.data.first()[CLAIMED_DELETE_KEY] ?: emptySet()

        open suspend fun getPendingOriginUid(): String? = dataStore.data.first()[ORIGIN_UID_KEY]

        open suspend fun clearClaimedSync(aliases: Collection<String>) {
            dataStore.edit { preferences ->
                val current = preferences[CLAIMED_SYNC_KEY] ?: emptySet()
                preferences[CLAIMED_SYNC_KEY] = current - aliases.toSet()
                clearOriginUidIfEmpty(preferences)
            }
        }

        open suspend fun clearClaimedDelete(aliases: Collection<String>) {
            dataStore.edit { preferences ->
                val current = preferences[CLAIMED_DELETE_KEY] ?: emptySet()
                preferences[CLAIMED_DELETE_KEY] = current - aliases.toSet()
                clearOriginUidIfEmpty(preferences)
            }
        }

        private fun clearOriginUidIfEmpty(preferences: androidx.datastore.preferences.core.MutablePreferences) {
            val empty =
                (preferences[PENDING_SYNC_KEY].isNullOrEmpty()) &&
                    (preferences[PENDING_DELETE_KEY].isNullOrEmpty()) &&
                    (preferences[CLAIMED_SYNC_KEY].isNullOrEmpty()) &&
                    (preferences[CLAIMED_DELETE_KEY].isNullOrEmpty())
            if (empty) {
                preferences.remove(ORIGIN_UID_KEY)
            }
        }

        open suspend fun clearAllPending() {
            dataStore.edit { preferences ->
                preferences.remove(PENDING_SYNC_KEY)
                preferences.remove(PENDING_DELETE_KEY)
                preferences.remove(CLAIMED_SYNC_KEY)
                preferences.remove(CLAIMED_DELETE_KEY)
                preferences.remove(ORIGIN_UID_KEY)
            }
        }

        /**
         * Wipes every stored BYOK entry in `byok_api_keys` and all pending/claimed sync markers
         * without enqueueing remote deletes. Used on sign-out and full account teardown.
         */
        open suspend fun clearAll() {
            prefs.edit().clear().commit()
            clearAllPending()
        }

        /**
         * Internal save for sync to avoid loop
         */
        internal fun saveFromRemote(
            credentialAlias: String,
            apiKey: String,
        ) {
            val normalizedAlias = normalizedAlias(credentialAlias) ?: return
            prefs.edit().putString(normalizedAlias, apiKey.trim()).commit()
        }

        internal fun deleteFromRemote(credentialAlias: String) {
            val normalizedAlias = normalizedAlias(credentialAlias) ?: return
            prefs.edit().remove(normalizedAlias).commit()
        }
    }

/**
 * ENC-557/ENC-1100: an alias/value pair is exempt from `api_keys` sync
 * when it must never be uploaded as a device key: the three search
 * aliases (proxy-only since ENC-1165; the stored value is a
 * `vaulted:<id>` marker or a dead legacy raw key with no reader), the
 * CAC password alias (the local connect-time copy only; its backup
 * copy lives in the BYOK vault server-side, never in `api_keys`), a
 * vault-marker alias itself (`vaulted:<vaultCredentialId>`), or a
 * vault-marker stored value under any alias. Device-key aliases for
 * media/TTS/live-voice assets are not exempt.
 */
private val SYNC_EXEMPT_LOCAL_ALIASES =
    setOf(
        ApiKeyManager.TAVILY_SEARCH_ALIAS,
        ApiKeyManager.EXA_SEARCH_ALIAS,
        ApiKeyManager.X_SEARCH_ALIAS,
        ApiKeyManager.CAC_MCP_PASSWORD_ALIAS,
    )

internal fun isEnrolledApiKeySyncExempt(
    credentialAlias: String,
    storedValue: String?,
): Boolean {
    val normalizedAlias = credentialAlias.trim()
    if (normalizedAlias in SYNC_EXEMPT_LOCAL_ALIASES) {
        return true
    }
    if (ByokVaultCredentialMarker.vaultCredentialIdFromAlias(normalizedAlias) != null) {
        return true
    }
    val normalizedValue = storedValue?.trim().orEmpty()
    return normalizedValue.isNotEmpty() &&
        ByokVaultCredentialMarker.vaultCredentialIdFromAlias(normalizedValue) != null
}

