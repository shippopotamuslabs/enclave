package com.browntowndev.enclave.core.infrastructure.data

import android.content.SharedPreferences
import com.browntowndev.enclave.core.infrastructure.data.repository.InMemoryPreferencesDataStore
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Hand-written test doubles for the core/data test source set (ENC-28).
 *
 * These replace MockK relaxed mocks for Enclave-owned DAOs and collaborators:
 * reads return relaxed-style defaults (empty / null / 0) unless a test programs
 * a result, and writes are recorded for state-based assertions.
 */

/** In-memory [SharedPreferences] backed by a plain map. */
class FakeSharedPreferences : SharedPreferences {
    val values = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()

    override fun getString(
        key: String?,
        defValue: String?,
    ): String? = values[key] as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(
        key: String?,
        defValues: MutableSet<String>?,
    ): MutableSet<String>? = (values[key] as? Set<String>)?.toMutableSet() ?: defValues

    override fun getInt(
        key: String?,
        defValue: Int,
    ): Int = values[key] as? Int ?: defValue

    override fun getLong(
        key: String?,
        defValue: Long,
    ): Long = values[key] as? Long ?: defValue

    override fun getFloat(
        key: String?,
        defValue: Float,
    ): Float = values[key] as? Float ?: defValue

    override fun getBoolean(
        key: String?,
        defValue: Boolean,
    ): Boolean = values[key] as? Boolean ?: defValue

    override fun contains(key: String?): Boolean = values.containsKey(key)

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    inner class Editor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private val removals = mutableSetOf<String>()
        private var clearAll = false

        override fun putString(
            key: String?,
            value: String?,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = value }

        override fun putStringSet(
            key: String?,
            values: MutableSet<String>?,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = values }

        override fun putInt(
            key: String?,
            value: Int,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = value }

        override fun putLong(
            key: String?,
            value: Long,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = value }

        override fun putFloat(
            key: String?,
            value: Float,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = value }

        override fun putBoolean(
            key: String?,
            value: Boolean,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = value }

        override fun remove(key: String?): SharedPreferences.Editor = apply { removals += key.orEmpty() }

        override fun clear(): SharedPreferences.Editor = apply { clearAll = true }

        override fun commit(): Boolean {
            applyChanges()
            return true
        }

        override fun apply() = applyChanges()

        private fun applyChanges() {
            if (clearAll) values.clear()
            removals.forEach { values.remove(it) }
            values.putAll(pending)
        }
    }
}

/**
 * [ApiKeyManager] fake: the real manager over in-memory stores, with the
 * sync-claim surface overridden by programmable state + recorded clears.
 */
class FakeApiKeyManager :
    ApiKeyManager(
        prefsProvider = { FakeSharedPreferences() },
        dataStore = InMemoryPreferencesDataStore(),
        syncScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    ) {
    var claimedSyncAliases: Set<String> = emptySet()
    var claimedDeleteAliases: Set<String> = emptySet()
    var pendingOriginUid: String? = null
    var clearAllPendingCallCount = 0
    val storedValues = mutableMapOf<String, String?>()
    val clearClaimedSyncCalls = mutableListOf<Collection<String>>()
    val clearClaimedDeleteCalls = mutableListOf<Collection<String>>()

    override fun get(credentialAlias: String): String? =
        if (credentialAlias in storedValues) {
            storedValues[credentialAlias]
        } else {
            // save() is final on ApiKeyManager and writes only to prefs; fall back to it
            // so save-then-get round-trips through this fake.
            super.get(credentialAlias)
        }

    override suspend fun getClaimedSyncAliases(): Set<String> = claimedSyncAliases

    override suspend fun getClaimedDeleteAliases(): Set<String> = claimedDeleteAliases

    override suspend fun getPendingOriginUid(): String? = pendingOriginUid

    override suspend fun clearAllPending() {
        clearAllPendingCallCount++
        claimedSyncAliases = emptySet()
        claimedDeleteAliases = emptySet()
        pendingOriginUid = null
    }

    override suspend fun clearClaimedSync(aliases: Collection<String>) {
        clearClaimedSyncCalls += aliases
        claimedSyncAliases = claimedSyncAliases - aliases.toSet()
    }

    override suspend fun clearClaimedDelete(aliases: Collection<String>) {
        clearClaimedDeleteCalls += aliases
        claimedDeleteAliases = claimedDeleteAliases - aliases.toSet()
    }
}
