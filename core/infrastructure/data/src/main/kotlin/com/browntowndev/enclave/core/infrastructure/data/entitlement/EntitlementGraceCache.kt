package com.browntowndev.enclave.core.infrastructure.data.entitlement

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class CachedEntitlement(
    val cachedAtMillis: Long,
    val expiryTimeMillis: Long?,
    val monotonicMillis: Long,
)

interface EntitlementGraceStore {
    fun read(uid: String): CachedEntitlement?

    fun write(
        uid: String,
        cachedAtMillis: Long,
        expiryTimeMillis: Long?,
        monotonicMillis: Long,
    )

    fun clear(uid: String)
}

internal object EntitlementGrace {
    const val WINDOW_MILLIS: Long = 7L * 24L * 60L * 60L * 1000L
    const val MONOTONIC_TOLERANCE_MILLIS: Long = 120_000L

    fun validEntitlement(
        cached: CachedEntitlement?,
        nowMillis: Long,
        monotonicNowMillis: Long,
    ): CachedEntitlement? {
        if (cached == null) return null
        val wallAge = nowMillis - cached.cachedAtMillis
        // A reboot resets elapsedRealtime, so a negative monotonic age fails closed.
        val monotonicAge = monotonicNowMillis - cached.monotonicMillis
        val expiry = cached.expiryTimeMillis
        val valid =
            wallAge in 0L..WINDOW_MILLIS &&
                monotonicAge >= 0L &&
                kotlin.math.abs(wallAge - monotonicAge) <= MONOTONIC_TOLERANCE_MILLIS &&
                (expiry == null || expiry > nowMillis)
        return if (valid) cached else null
    }
}

@Singleton
class SharedPreferencesEntitlementGraceStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : EntitlementGraceStore {
        private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        override fun read(uid: String): CachedEntitlement? {
            if (!prefs.contains(atKey(uid)) || !prefs.contains(monotonicKey(uid))) return null
            val expiry = prefs.getLong(expiryKey(uid), NO_EXPIRY)
            return CachedEntitlement(
                cachedAtMillis = prefs.getLong(atKey(uid), 0L),
                expiryTimeMillis = if (expiry == NO_EXPIRY) null else expiry,
                monotonicMillis = prefs.getLong(monotonicKey(uid), 0L),
            )
        }

        override fun write(
            uid: String,
            cachedAtMillis: Long,
            expiryTimeMillis: Long?,
            monotonicMillis: Long,
        ) {
            prefs
                .edit()
                .putLong(atKey(uid), cachedAtMillis)
                .putLong(expiryKey(uid), expiryTimeMillis ?: NO_EXPIRY)
                .putLong(monotonicKey(uid), monotonicMillis)
                .commit()
        }

        override fun clear(uid: String) {
            prefs
                .edit()
                .remove(atKey(uid))
                .remove(expiryKey(uid))
                .remove(monotonicKey(uid))
                .commit()
        }

        private fun atKey(uid: String) = "entitled_at_$uid"

        private fun expiryKey(uid: String) = "entitled_expiry_$uid"

        private fun monotonicKey(uid: String) = "entitled_mono_$uid"

        private companion object {
            const val PREFS_NAME = "entitlement_grace"
            const val NO_EXPIRY = -1L
        }
    }
