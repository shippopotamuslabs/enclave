package com.browntowndev.enclave.core.infrastructure.data.entitlement

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(sdk = [35])
class EntitlementGraceCacheTest {
    private val now = 1_700_000_000_000L
    private lateinit var store: SharedPreferencesEntitlementGraceStore

    @BeforeEach
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("entitlement_grace", Context.MODE_PRIVATE).edit().clear().commit()
        store = SharedPreferencesEntitlementGraceStore(context)
    }

    @Test
    fun `store round-trips per uid entries`() {
        store.write(uid = "alice", cachedAtMillis = now, expiryTimeMillis = now + 5_000L)
        store.write(uid = "bob", cachedAtMillis = now, expiryTimeMillis = null)
        assertEquals(
            CachedEntitlement(cachedAtMillis = now, expiryTimeMillis = now + 5_000L),
            store.read("alice"),
        )
        assertEquals(
            CachedEntitlement(cachedAtMillis = now, expiryTimeMillis = null),
            store.read("bob"),
        )
        assertNull(store.read("carol"))
    }

    @Test
    fun `store clear removes only that uid`() {
        store.write(uid = "alice", cachedAtMillis = now, expiryTimeMillis = null)
        store.write(uid = "bob", cachedAtMillis = now, expiryTimeMillis = null)
        store.clear("alice")
        assertNull(store.read("alice"))
        assertEquals(
            CachedEntitlement(cachedAtMillis = now, expiryTimeMillis = null),
            store.read("bob"),
        )
    }
}
