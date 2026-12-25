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
    fun `cache inside grace window stays valid`() {
        val cached = CachedEntitlement(cachedAtMillis = now - 1_000L, expiryTimeMillis = null)
        assertEquals(cached, EntitlementGrace.validEntitlement(cached, now))
    }

    @Test
    fun `cache at grace boundary stays valid`() {
        val cached = CachedEntitlement(cachedAtMillis = now - EntitlementGrace.WINDOW_MILLIS, expiryTimeMillis = null)
        assertEquals(cached, EntitlementGrace.validEntitlement(cached, now))
    }

    @Test
    fun `cache past grace window is invalid`() {
        val cached =
            CachedEntitlement(cachedAtMillis = now - EntitlementGrace.WINDOW_MILLIS - 1L, expiryTimeMillis = null)
        assertNull(EntitlementGrace.validEntitlement(cached, now))
    }

    @Test
    fun `cache with passed expiry is invalid inside grace window`() {
        val cached = CachedEntitlement(cachedAtMillis = now - 1_000L, expiryTimeMillis = now - 1L)
        assertNull(EntitlementGrace.validEntitlement(cached, now))
    }

    @Test
    fun `cache with future expiry stays valid`() {
        val cached = CachedEntitlement(cachedAtMillis = now - 1_000L, expiryTimeMillis = now + 1_000L)
        assertEquals(cached, EntitlementGrace.validEntitlement(cached, now))
    }

    @Test
    fun `missing cache is invalid`() {
        assertNull(EntitlementGrace.validEntitlement(null, now))
    }

    @Test
    fun `store round-trips per uid entries`() {
        store.write("alice", now, now + 5_000L)
        store.write("bob", now, null)
        assertEquals(CachedEntitlement(now, now + 5_000L), store.read("alice"))
        assertEquals(CachedEntitlement(now, null), store.read("bob"))
        assertNull(store.read("carol"))
    }

    @Test
    fun `store clear removes only that uid`() {
        store.write("alice", now, null)
        store.write("bob", now, null)
        store.clear("alice")
        assertNull(store.read("alice"))
        assertEquals(CachedEntitlement(now, null), store.read("bob"))
    }
}
