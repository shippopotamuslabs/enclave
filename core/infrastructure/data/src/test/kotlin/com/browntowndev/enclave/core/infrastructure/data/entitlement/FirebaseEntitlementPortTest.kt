@file:Suppress("ForbiddenMockKInTests") // FirebaseAuth/Firestore SDK types have no JVM fake in this module (ENC-28 pattern).

package com.browntowndev.enclave.core.infrastructure.data.entitlement

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SnapshotMetadata
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [35])
class FirebaseEntitlementPortTest {
    private class FakeGraceStore : EntitlementGraceStore {
        val entries = mutableMapOf<String, CachedEntitlement>()
        val clearedUids = mutableListOf<String>()

        override fun read(uid: String): CachedEntitlement? = entries[uid]

        override fun write(
            uid: String,
            cachedAtMillis: Long,
            expiryTimeMillis: Long?,
            monotonicMillis: Long,
        ) {
            entries[uid] =
                CachedEntitlement(
                    cachedAtMillis = cachedAtMillis,
                    expiryTimeMillis = expiryTimeMillis,
                    monotonicMillis = monotonicMillis,
                )
        }

        override fun clear(uid: String) {
            clearedUids += uid
            entries.remove(uid)
        }
    }

    private class FakeMonotonicClock(
        var now: Long,
    ) : MonotonicClock {
        override fun elapsedRealtimeMillis(): Long = now
    }

    private val firebaseAuth = mockk<FirebaseAuth>(relaxed = true)
    private val firestore = mockk<FirebaseFirestore>(relaxed = true)
    private val clock = TestClock(NOW)
    private val monotonicClock = FakeMonotonicClock(MONO_NOW)
    private val graceStore = FakeGraceStore()
    private val loggingPort = FakeLoggingPort()
    private val authListenerSlot = slot<FirebaseAuth.AuthStateListener>()
    private val stripeListenerSlot = slot<EventListener<DocumentSnapshot>>()
    private val overrideListenerSlot = slot<EventListener<DocumentSnapshot>>()
    private var currentUid: String? = null
    private lateinit var context: Context

    @BeforeEach
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ensureConfigBackedFirebaseApp()
        graceStore.entries.clear()
        graceStore.clearedUids.clear()
        clock.setTime(NOW)
        monotonicClock.now = MONO_NOW
        currentUid = null

        every { firebaseAuth.addAuthStateListener(capture(authListenerSlot)) } returns Unit
        val user = mockk<FirebaseUser>(relaxed = true)
        every { user.uid } answers { currentUid!! }
        every { firebaseAuth.currentUser } answers { if (currentUid == null) null else user }

        val usersCollection = mockk<CollectionReference>(relaxed = true)
        val userDocument = mockk<DocumentReference>(relaxed = true)
        val entitlementCollection = mockk<CollectionReference>(relaxed = true)
        val stripeDocument = mockk<DocumentReference>(relaxed = true)
        val overrideDocument = mockk<DocumentReference>(relaxed = true)
        val registration = mockk<ListenerRegistration>(relaxed = true)
        every { firestore.collection("users") } returns usersCollection
        every { usersCollection.document(any<String>()) } returns userDocument
        every { userDocument.collection("entitlement") } returns entitlementCollection
        every { entitlementCollection.document(STRIPE_DOC_ID) } returns stripeDocument
        every { entitlementCollection.document(OVERRIDE_DOC_ID) } returns overrideDocument
        every { stripeDocument.addSnapshotListener(capture(stripeListenerSlot)) } returns registration
        every { overrideDocument.addSnapshotListener(capture(overrideListenerSlot)) } returns registration
    }

    private fun ensureConfigBackedFirebaseApp() {
        if (FirebaseAvailability.isConfigBacked(context)) return
        runCatching {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions
                    .Builder()
                    .setProjectId("enclave-test-project")
                    .setApplicationId("1:123456789:android:abc123")
                    .setApiKey("test-api-key")
                    .build(),
            )
        }
    }

    private fun createPort(externalScope: CoroutineScope = TestScope(UnconfinedTestDispatcher())) =
        FirebaseEntitlementPort(
            firebaseAuth = firebaseAuth,
            firestore = firestore,
            context = context,
            externalScope = externalScope,
            clock = clock,
            loggingPort = loggingPort,
            graceStore = graceStore,
            monotonicClock = monotonicClock,
        )

    private fun signIn(uid: String) {
        currentUid = uid
        authListenerSlot.captured.onAuthStateChanged(firebaseAuth)
    }

    private fun snapshot(
        data: Map<String, Any?>?,
        isFromCache: Boolean = false,
    ): DocumentSnapshot {
        val metadata = mockk<SnapshotMetadata>(relaxed = true)
        every { metadata.isFromCache } returns isFromCache
        return mockk<DocumentSnapshot>(relaxed = true).also { snapshot ->
            every { snapshot.data } returns data
            every { snapshot.metadata } returns metadata
        }
    }

    private fun emitStripe(
        data: Map<String, Any?>?,
        isFromCache: Boolean = false,
    ) {
        stripeListenerSlot.captured.onEvent(snapshot(data, isFromCache), null)
    }

    private fun emitOverride(
        data: Map<String, Any?>?,
        isFromCache: Boolean = false,
    ) {
        overrideListenerSlot.captured.onEvent(snapshot(data, isFromCache), null)
    }

    private fun emitEntitled() {
        emitStripe(mapOf("active" to true, "expiryTimeMillis" to FUTURE_EXPIRY))
        emitOverride(emptyMap())
    }

    @Test
    fun `valid cache seeds entitled on sign-in before any snapshot`() {
        graceStore.entries["alice"] =
            CachedEntitlement(cachedAtMillis = NOW - 1_000L, expiryTimeMillis = null, monotonicMillis = MONO_NOW - 1_000L)
        val port = createPort()
        signIn("alice")
        assertEquals(EntitlementState.Entitled(expiryTimeMillis = null), port.entitlementState.value)
    }

    @Test
    fun `expired grace cache seeds unknown on sign-in`() {
        val age = EntitlementGrace.WINDOW_MILLIS + 1_000L
        graceStore.entries["alice"] =
            CachedEntitlement(cachedAtMillis = NOW - age, expiryTimeMillis = null, monotonicMillis = MONO_NOW - age)
        val port = createPort()
        signIn("alice")
        assertEquals(EntitlementState.Checking, port.entitlementState.value)
    }

    @Test
    fun `rollback cache seeds unknown on sign-in`() {
        graceStore.entries["alice"] =
            CachedEntitlement(
                cachedAtMillis = NOW - 60_000L,
                expiryTimeMillis = null,
                monotonicMillis = MONO_NOW - 3_600_000L,
            )
        val port = createPort()
        signIn("alice")
        assertEquals(EntitlementState.Checking, port.entitlementState.value)
    }

    @Test
    fun `listener error after resolved keeps the resolved state`() {
        val port = createPort()
        signIn("alice")
        emitEntitled()
        assertTrue(port.entitlementState.value is EntitlementState.Entitled)
        stripeListenerSlot.captured.onEvent(null, mockk<com.google.firebase.firestore.FirebaseFirestoreException>(relaxed = true))
        assertTrue(port.entitlementState.value is EntitlementState.Entitled)
    }

    @Test
    fun `entitled snapshot writes the grace cache`() {
        val port = createPort()
        signIn("alice")
        emitEntitled()
        assertEquals(
            CachedEntitlement(cachedAtMillis = NOW, expiryTimeMillis = FUTURE_EXPIRY, monotonicMillis = MONO_NOW),
            graceStore.entries["alice"],
        )
    }

    @Test
    fun `not entitled snapshot clears the grace cache`() {
        graceStore.entries["alice"] =
            CachedEntitlement(cachedAtMillis = NOW - 1_000L, expiryTimeMillis = null, monotonicMillis = MONO_NOW - 1_000L)
        val port = createPort()
        signIn("alice")
        emitStripe(mapOf("active" to false))
        emitOverride(emptyMap())
        assertEquals(EntitlementState.NotEntitled, port.entitlementState.value)
        assertNull(graceStore.entries["alice"])
        assertEquals(listOf("alice"), graceStore.clearedUids)
    }

    @Test
    fun `cache-served snapshots are ignored until a server snapshot lands`() {
        val port = createPort()
        signIn("alice")
        emitStripe(mapOf("active" to true, "expiryTimeMillis" to FUTURE_EXPIRY), isFromCache = true)
        emitOverride(emptyMap(), isFromCache = true)
        assertEquals(EntitlementState.Checking, port.entitlementState.value)
        assertTrue(graceStore.entries.isEmpty())
        emitEntitled()
        assertTrue(port.entitlementState.value is EntitlementState.Entitled)
    }

    @Test
    fun `seeded entitled revalidates to unknown when the grace deadline passes`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            graceStore.entries["alice"] =
                CachedEntitlement(cachedAtMillis = NOW - 1_000L, expiryTimeMillis = null, monotonicMillis = MONO_NOW - 1_000L)
            val port = createPort(externalScope = scope)
            scope.runCurrent()
            signIn("alice")
            assertEquals(EntitlementState.Entitled(expiryTimeMillis = null), port.entitlementState.value)

            clock.setTime(NOW + EntitlementGrace.WINDOW_MILLIS + 1_000L)
            monotonicClock.now = MONO_NOW + EntitlementGrace.WINDOW_MILLIS + 1_000L
            scope.testScheduler.advanceTimeBy(EntitlementGrace.WINDOW_MILLIS + 1_000L)
            scope.runCurrent()

            assertEquals(EntitlementState.Checking, port.entitlementState.value)
        }

    @Test
    fun `cache-served override snapshot does not complete resolution`() {
        val port = createPort()
        signIn("alice")
        emitStripe(mapOf("active" to true, "expiryTimeMillis" to FUTURE_EXPIRY))
        emitOverride(mapOf("freeAccess" to true), isFromCache = true)
        assertEquals(EntitlementState.Checking, port.entitlementState.value)
        emitOverride(mapOf("freeAccess" to true))
        assertEquals(EntitlementState.Entitled(expiryTimeMillis = null), port.entitlementState.value)
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
        const val MONO_NOW = 500_000_000L
        const val FUTURE_EXPIRY = 1_800_000_000_000L
    }
}
