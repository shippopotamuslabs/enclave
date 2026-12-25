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
    private val monoNow = 500_000_000L
    private lateinit var store: SharedPreferencesEntitlementGraceStore

    private fun cached(
        ageMillis: Long,
        expiryTimeMillis: Long? = null,
    ) = CachedEntitlement(
        cachedAtMillis = now - ageMillis,
        expiryTimeMillis = expiryTimeMillis,
        monotonicMillis = monoNow - ageMillis,
    )

    @BeforeEach
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("entitlement_grace", Context.MODE_PRIVATE).edit().clear().commit()
        store = SharedPreferencesEntitlementGraceStore(context)
    }

    @Test
    fun `cache inside grace window stays valid`() {
        assertEquals(cached(1_000L), EntitlementGrace.validEntitlement(cached(1_000L), now, monoNow))
    }

    @Test
    fun `cache at grace boundary stays valid`() {
        assertEquals(
            cached(EntitlementGrace.WINDOW_MILLIS),
            EntitlementGrace.validEntitlement(cached(EntitlementGrace.WINDOW_MILLIS), now, monoNow),
        )
    }

    @Test
    fun `cache past grace window is invalid`() {
        assertNull(
            EntitlementGrace.validEntitlement(cached(EntitlementGrace.WINDOW_MILLIS + 1L), now, monoNow),
        )
    }

    @Test
    fun `cache with passed expiry is invalid inside grace window`() {
        assertNull(EntitlementGrace.validEntitlement(cached(1_000L, expiryTimeMillis = now - 1L), now, monoNow))
    }

    @Test
    fun `cache with future expiry stays valid`() {
        assertEquals(
            cached(1_000L, expiryTimeMillis = now + 1_000L),
            EntitlementGrace.validEntitlement(cached(1_000L, expiryTimeMillis = now + 1_000L), now, monoNow),
        )
    }

    @Test
    fun `missing cache is invalid`() {
        assertNull(EntitlementGrace.validEntitlement(null, now, monoNow))
    }

    @Test
    fun `wall clock rollback into the valid interval is rejected`() {
        val entry = cached(ageMillis = 3_600_000L)
        val rolledBackWallNow = entry.cachedAtMillis + 60_000L
        assertNull(EntitlementGrace.validEntitlement(entry, rolledBackWallNow, monoNow))
    }

    @Test
    fun `wall clock jump forward beyond monotonic drift is rejected`() {
        val entry = cached(ageMillis = 60_000L)
        assertNull(EntitlementGrace.validEntitlement(entry, now + 3_600_000L, monoNow))
    }

    @Test
    fun `reboot reset monotonic anchor is rejected`() {
        val entry = cached(ageMillis = 60_000L)
        assertNull(EntitlementGrace.validEntitlement(entry, now, monotonicNowMillis = 1_000L))
    }

    @Test
    fun `small clock drift inside tolerance stays valid`() {
        val entry = cached(ageMillis = 60_000L)
        assertEquals(entry, EntitlementGrace.validEntitlement(entry, now + 30_000L, monoNow))
    }

    @Test
    fun `store round-trips per uid entries`() {
        store.write(uid = "alice", cachedAtMillis = now, expiryTimeMillis = now + 5_000L, monotonicMillis = monoNow)
        store.write(uid = "bob", cachedAtMillis = now, expiryTimeMillis = null, monotonicMillis = monoNow)
        assertEquals(
            CachedEntitlement(cachedAtMillis = now, expiryTimeMillis = now + 5_000L, monotonicMillis = monoNow),
            store.read("alice"),
        )
        assertEquals(
            CachedEntitlement(cachedAtMillis = now, expiryTimeMillis = null, monotonicMillis = monoNow),
            store.read("bob"),
        )
        assertNull(store.read("carol"))
    }

    @Test
    fun `store clear removes only that uid`() {
        store.write(uid = "alice", cachedAtMillis = now, expiryTimeMillis = null, monotonicMillis = monoNow)
        store.write(uid = "bob", cachedAtMillis = now, expiryTimeMillis = null, monotonicMillis = monoNow)
        store.clear("alice")
        assertNull(store.read("alice"))
        assertEquals(
            CachedEntitlement(cachedAtMillis = now, expiryTimeMillis = null, monotonicMillis = monoNow),
            store.read("bob"),
        )
    }
}
