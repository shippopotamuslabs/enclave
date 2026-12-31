package com.browntowndev.enclave.core.infrastructure.data.entitlement

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Durable per-uid store for the last-known entitled verdict.
 * `cachedAtMillis` and `expiryTimeMillis` are checked by `FirebaseEntitlementPort`
 * on fallback to enforce a bounded 7-day offline window and expiry.
 */
data class CachedEntitlement(
    val cachedAtMillis: Long,
    val expiryTimeMillis: Long?,
)

interface EntitlementGraceStore {
    fun read(uid: String): CachedEntitlement?

    fun write(
        uid: String,
        cachedAtMillis: Long,
        expiryTimeMillis: Long?,
    )

    fun clear(uid: String)
}

@Singleton
class SharedPreferencesEntitlementGraceStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : EntitlementGraceStore {
        private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        override fun read(uid: String): CachedEntitlement? {
            if (!prefs.contains(atKey(uid))) return null
            val expiry = prefs.getLong(expiryKey(uid), NO_EXPIRY)
            return CachedEntitlement(
                cachedAtMillis = prefs.getLong(atKey(uid), 0L),
                expiryTimeMillis = if (expiry == NO_EXPIRY) null else expiry,
            )
        }

        override fun write(
            uid: String,
            cachedAtMillis: Long,
            expiryTimeMillis: Long?,
        ) {
            val committed =
                prefs
                    .edit()
                    .putLong(atKey(uid), cachedAtMillis)
                    .putLong(expiryKey(uid), expiryTimeMillis ?: NO_EXPIRY)
                    .commit()
            if (!committed) throw IllegalStateException("Failed to persist entitlement grace cache")
        }

        override fun clear(uid: String) {
            val committed =
                prefs
                    .edit()
                    .remove(atKey(uid))
                    .remove(expiryKey(uid))
                    .commit()
            if (!committed) throw IllegalStateException("Failed to clear entitlement grace cache")
        }

        private fun atKey(uid: String) = "entitled_at_$uid"

        private fun expiryKey(uid: String) = "entitled_expiry_$uid"

        private companion object {
            const val PREFS_NAME = "entitlement_grace"
            const val NO_EXPIRY = -1L
        }
    }
