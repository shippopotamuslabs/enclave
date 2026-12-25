package com.browntowndev.enclave.core.infrastructure.data.entitlement

import android.content.Context

internal data class CachedEntitlement(
    val cachedAtMillis: Long,
    val expiryTimeMillis: Long?,
)

internal interface EntitlementGraceStore {
    fun read(uid: String): CachedEntitlement?

    fun write(
        uid: String,
        cachedAtMillis: Long,
        expiryTimeMillis: Long?,
    )

    fun clear(uid: String)
}

internal object EntitlementGrace {
    const val WINDOW_MILLIS: Long = 7L * 24L * 60L * 60L * 1000L

    fun validEntitlement(
        cached: CachedEntitlement?,
        nowMillis: Long,
    ): CachedEntitlement? {
        if (cached == null) return null
        val age = nowMillis - cached.cachedAtMillis
        if (age < 0L || age > WINDOW_MILLIS) return null
        val expiry = cached.expiryTimeMillis
        if (expiry != null && expiry <= nowMillis) return null
        return cached
    }
}

internal class SharedPreferencesEntitlementGraceStore(
    context: Context,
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
        prefs
            .edit()
            .putLong(atKey(uid), cachedAtMillis)
            .putLong(expiryKey(uid), expiryTimeMillis ?: NO_EXPIRY)
            .apply()
    }

    override fun clear(uid: String) {
        prefs
            .edit()
            .remove(atKey(uid))
            .remove(expiryKey(uid))
            .apply()
    }

    private fun atKey(uid: String) = "entitled_at_$uid"

    private fun expiryKey(uid: String) = "entitled_expiry_$uid"

    private companion object {
        const val PREFS_NAME = "entitlement_grace"
        const val NO_EXPIRY = -1L
    }
}
