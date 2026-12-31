@file:Suppress("ForbiddenMockKInTests") // FirebaseAuth/FirebaseFunctions SDK types have no JVM fake in this module (ENC-28 pattern).

package com.browntowndev.enclave.core.infrastructure.data.entitlement

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.browntowndev.enclave.application.port.telemetry.DecisionTracingVerbosePort
import com.browntowndev.enclave.application.port.telemetry.NoopDecisionTracingVerbosePort
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.testing.FakeDecisionTracingVerbosePort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.entitlement.EntitlementDenial
import com.browntowndev.enclave.domain.model.entitlement.EntitlementRouteTarget
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.CheckTrigger
import com.browntowndev.enclave.domain.model.telemetry.DecisionDenialKind
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.EntitlementStateKind
import com.browntowndev.enclave.domain.model.telemetry.GraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.StateTransitionCause
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.HttpsCallableReference
import com.google.firebase.functions.HttpsCallableResult
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.tasks.asTask
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
        var writeFailure: Throwable? = null
        var clearFailure: Throwable? = null

        override fun read(uid: String): CachedEntitlement? = entries[uid]

        override fun write(
            uid: String,
            cachedAtMillis: Long,
            expiryTimeMillis: Long?,
        ) {
            writeFailure?.let { throw it }
            entries[uid] = CachedEntitlement(cachedAtMillis, expiryTimeMillis)
        }

        override fun clear(uid: String) {
            clearedUids += uid
            clearFailure?.let { throw it }
            entries.remove(uid)
        }
    }

    private val firebaseAuth = mockk<FirebaseAuth>(relaxed = true)
    private val functions = mockk<FirebaseFunctions>()
    private val callable = mockk<HttpsCallableReference>()
    private val clock = TestClock(NOW)
    private val graceStore = FakeGraceStore()
    private val telemetry = FakeTelemetry()
    private val authListenerSlot = slot<FirebaseAuth.AuthStateListener>()
    private var currentUid: String? = null
    private lateinit var context: Context

    @BeforeEach
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (!FirebaseAvailability.isConfigBacked(context)) {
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
        graceStore.entries.clear()
        graceStore.clearedUids.clear()
        graceStore.writeFailure = null
        graceStore.clearFailure = null
        telemetry.emittedEvents.clear()
        clock.setTime(NOW)
        currentUid = null
        every { firebaseAuth.addAuthStateListener(capture(authListenerSlot)) } returns Unit
        val user = mockk<FirebaseUser>(relaxed = true)
        every { user.uid } answers { currentUid!! }
        every { firebaseAuth.currentUser } answers { if (currentUid == null) null else user }
        every { functions.getHttpsCallable(FirebaseEntitlementPort.CALLABLE_NAME) } returns callable
    }

    private fun callableResult(data: Map<String, Any?>): HttpsCallableResult {
        val constructor = HttpsCallableResult::class.java.getDeclaredConstructor(Any::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(data)
    }

    private fun stubCallableResult(data: Map<String, Any?>) {
        every { callable.call(any()) } returns Tasks.forResult(callableResult(data))
    }

    private fun createPort(
        scope: TestScope,
        verbosePort: DecisionTracingVerbosePort = NoopDecisionTracingVerbosePort,
    ) =
        FirebaseEntitlementPort(
            deps = EntitlementCheckDeps(firebaseAuth, functions, context, scope),
            clock = clock,
            graceStore = graceStore,
            decisionTracingVerbosePort = verbosePort,
            telemetryProvider = javax.inject.Provider { telemetry },
        )

    private fun signIn(uid: String) {
        currentUid = uid
        authListenerSlot.captured.onAuthStateChanged(firebaseAuth)
    }

    @Test
    fun `success entitled admits and persists verdict`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            stubCallableResult(mapOf("entitled" to true, "expiryTimeMillis" to FUTURE_EXPIRY))
            val port = createPort(scope)
            signIn("alice")
            scope.runCurrent()

            assertEquals(EntitlementState.Entitled(FUTURE_EXPIRY), port.entitlementState.value)
            assertEquals(FUTURE_EXPIRY, graceStore.entries["alice"]?.expiryTimeMillis)
            assertEquals(NOW, graceStore.entries["alice"]?.cachedAtMillis)
        }

    @Test
    fun `grace store write failure lands entitled and traces the failure`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            graceStore.writeFailure = IllegalStateException("store down")
            stubCallableResult(mapOf("entitled" to true, "expiryTimeMillis" to FUTURE_EXPIRY))
            val port = createPort(scope)
            signIn("alice")
            scope.runCurrent()

            assertEquals(EntitlementState.Entitled(FUTURE_EXPIRY), port.entitlementState.value)
            assertTrue(
                telemetry.emittedDecisionTraceOutcomes.any { trace ->
                    trace.point == DecisionTracePoint.GRACE_STORE && trace.graceOutcome == GraceOutcome.WRITE_FAILURE
                },
                "expected GRACE_STORE WRITE_FAILURE trace, got ${telemetry.emittedDecisionTraceOutcomes}",
            )
        }

    @Test
    fun `auto retry recovers without an explicit retry call`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            var invocations = 0
            every { callable.call(any()) } answers {
                invocations++
                if (invocations == 1) {
                    Tasks.forException(RuntimeException("offline"))
                } else {
                    Tasks.forResult(callableResult(mapOf("entitled" to true, "expiryTimeMillis" to FUTURE_EXPIRY)))
                }
            }
            val port = createPort(scope)
            signIn("alice")
            scope.runCurrent()
            assertEquals(EntitlementState.Checking, port.entitlementState.value)
            assertEquals(1, invocations)

            scope.advanceTimeBy(FirebaseEntitlementPort.CHECK_RETRY_INITIAL_DELAY_MS + 1L)
            scope.runCurrent()

            assertEquals(2, invocations)
            assertEquals(EntitlementState.Entitled(FUTURE_EXPIRY), port.entitlementState.value)
        }

    @Test
    fun `auto retry stops after the bounded attempt count`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            var invocations = 0
            every { callable.call(any()) } answers {
                invocations++
                Tasks.forException(RuntimeException("offline"))
            }
            val port = createPort(scope)
            signIn("alice")
            scope.runCurrent()

            scope.advanceTimeBy(10L * 60L * 1000L)
            scope.runCurrent()

            assertEquals(FirebaseEntitlementPort.CHECK_MAX_ATTEMPTS, invocations)
            assertEquals(EntitlementState.Error, port.entitlementState.value)
        }

    @Test
    fun `decision traces cover check start outcome transition and denial`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            stubCallableResult(mapOf("entitled" to true, "expiryTimeMillis" to FUTURE_EXPIRY))
            val port = createPort(scope)
            signIn("alice")
            scope.runCurrent()

            val traces = telemetry.emittedDecisionTraceOutcomes
            val started = traces.filter { it.point == DecisionTracePoint.CHECK_STARTED }
            assertTrue(started.any { it.trigger == CheckTrigger.AUTH_STATE && (it.generation ?: 0L) >= 1L }, "$traces")
            assertTrue(
                traces.any { trace ->
                    trace.point == DecisionTracePoint.CHECK_OUTCOME &&
                        trace.entitlementStateKind == EntitlementStateKind.ENTITLED
                },
                "$traces",
            )
            assertTrue(
                traces.any { trace ->
                    trace.point == DecisionTracePoint.STATE_TRANSITION &&
                        trace.previousStateKind == EntitlementStateKind.CHECKING &&
                        trace.entitlementStateKind == EntitlementStateKind.ENTITLED &&
                        trace.transitionCause == StateTransitionCause.VERDICT_ENTITLED
                },
                "$traces",
            )

            port.reportEntitlementDenial(EntitlementDenial.SubscriptionRequired)
            scope.runCurrent()
            assertTrue(
                telemetry.emittedDecisionTraceOutcomes.any { trace ->
                    trace.point == DecisionTracePoint.DENIAL_REPORTED &&
                        trace.denialKind == DecisionDenialKind.SUBSCRIPTION_REQUIRED
                },
                "${telemetry.emittedDecisionTraceOutcomes}",
            )
        }

    @Test
    fun `verbose grace traces are skipped while decision traces still emit`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            stubCallableResult(mapOf("entitled" to true, "expiryTimeMillis" to FUTURE_EXPIRY))
            val port = createPort(scope, FakeDecisionTracingVerbosePort(enabled = false))
            signIn("alice")
            scope.runCurrent()

            assertEquals(EntitlementState.Entitled(FUTURE_EXPIRY), port.entitlementState.value)
            val traces = telemetry.emittedDecisionTraceOutcomes
            assertTrue(traces.any { it.point == DecisionTracePoint.CHECK_STARTED }, "$traces")
            assertFalse(
                traces.any { trace ->
                    trace.point == DecisionTracePoint.GRACE_STORE && trace.graceOutcome == GraceOutcome.WRITE_SUCCESS
                },
                "$traces",
            )
        }

    @Test
    fun `verbose grace traces emit when the flag is enabled`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            stubCallableResult(mapOf("entitled" to true, "expiryTimeMillis" to FUTURE_EXPIRY))
            val port = createPort(scope, FakeDecisionTracingVerbosePort(enabled = true))
            signIn("alice")
            scope.runCurrent()

            assertTrue(
                telemetry.emittedDecisionTraceOutcomes.any { trace ->
                    trace.point == DecisionTracePoint.GRACE_STORE && trace.graceOutcome == GraceOutcome.WRITE_SUCCESS
                },
                "${telemetry.emittedDecisionTraceOutcomes}",
            )
        }

    @Test
    fun `success not entitled paywalls and clears cached verdict`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            graceStore.entries["alice"] = CachedEntitlement(NOW - 1_000L, null)
            stubCallableResult(mapOf("entitled" to false, "expiryTimeMillis" to null))
            val port = createPort(scope)
            signIn("alice")
            scope.runCurrent()

            assertEquals(EntitlementState.NotEntitled, port.entitlementState.value)
            assertNull(graceStore.entries["alice"])
            assertEquals(listOf("alice"), graceStore.clearedUids)
        }

    @Test
    fun `not entitled verdict with failing clear lands on error and traces clear failure`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            graceStore.clearFailure = IllegalStateException("store down")
            stubCallableResult(mapOf("entitled" to false, "expiryTimeMillis" to null))
            val port = createPort(scope)
            signIn("alice")
            scope.runCurrent()

            assertEquals(EntitlementState.Error, port.entitlementState.value)
            assertTrue(
                telemetry.emittedDecisionTraceOutcomes.any { trace ->
                    trace.point == DecisionTracePoint.GRACE_STORE && trace.graceOutcome == GraceOutcome.CLEAR_FAILURE
                },
                "expected GRACE_STORE CLEAR_FAILURE trace, got ${telemetry.emittedDecisionTraceOutcomes}",
            )
        }

    @Test
    fun `subscribe denial with failing clear lands on error`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            stubCallableResult(mapOf("entitled" to true, "expiryTimeMillis" to FUTURE_EXPIRY))
            val port = createPort(scope)
            port.routeEvents.test {
                signIn("alice")
                scope.runCurrent()
                assertEquals(EntitlementState.Entitled(FUTURE_EXPIRY), port.entitlementState.value)

                graceStore.clearFailure = IllegalStateException("store down")
                port.reportEntitlementDenial(EntitlementDenial.SubscriptionRequired)
                assertEquals(EntitlementRouteTarget.Subscribe, awaitItem())
                scope.runCurrent()
                assertEquals(EntitlementState.Error, port.entitlementState.value)
                assertTrue(
                    telemetry.emittedDecisionTraceOutcomes.any { trace ->
                        trace.point == DecisionTracePoint.GRACE_STORE &&
                            trace.graceOutcome == GraceOutcome.CLEAR_FAILURE
                    },
                    "expected GRACE_STORE CLEAR_FAILURE trace, got ${telemetry.emittedDecisionTraceOutcomes}",
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `failure with valid cached verdict admits without paywall or error`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            graceStore.entries["alice"] = CachedEntitlement(NOW - 1_000L, FUTURE_EXPIRY)
            every { callable.call(any()) } returns Tasks.forException(RuntimeException("network down"))
            val port = createPort(scope)
            signIn("alice")
            scope.runCurrent()

            assertEquals(EntitlementState.Entitled(FUTURE_EXPIRY), port.entitlementState.value)
        }

    @Test
    fun `failure with expired or stale cached verdict enters error state`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            every { callable.call(any()) } returns Tasks.forException(RuntimeException("offline"))
            graceStore.entries["alice"] = CachedEntitlement(NOW - 1_000L, NOW - 1L)
            val port = createPort(scope)
            signIn("alice")
            scope.runCurrent()
            assertEquals(EntitlementState.Checking, port.entitlementState.value)
            scope.advanceTimeBy(10L * 60L * 1000L)
            scope.runCurrent()
            assertEquals(EntitlementState.Error, port.entitlementState.value)

            graceStore.entries["alice"] =
                CachedEntitlement(NOW - FirebaseEntitlementPort.FALLBACK_WINDOW_MILLIS - 1L, null)
            port.retry()
            scope.runCurrent()
            assertEquals(EntitlementState.Checking, port.entitlementState.value)
            scope.advanceTimeBy(10L * 60L * 1000L)
            scope.runCurrent()
            assertEquals(EntitlementState.Error, port.entitlementState.value)
        }

    @Test
    fun `failure with no cache stays checking and retry recovers`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            every { callable.call(any()) } returns Tasks.forException(RuntimeException("offline"))
            val port = createPort(scope)
            signIn("alice")
            scope.runCurrent()
            assertEquals(EntitlementState.Checking, port.entitlementState.value)

            stubCallableResult(mapOf("entitled" to true, "expiryTimeMillis" to null))
            port.retry()
            scope.runCurrent()
            assertEquals(EntitlementState.Entitled(null), port.entitlementState.value)
        }

    @Test
    fun `timeout with no cache enters error and loading holds only while in flight`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            val pending = CompletableDeferred<HttpsCallableResult>()
            every { callable.call(any()) } returns pending.asTask()
            val port = createPort(scope)
            signIn("alice")
            assertEquals(EntitlementState.Checking, port.entitlementState.value)

            scope.advanceTimeBy(FirebaseEntitlementPort.CHECK_TIMEOUT_MS + 1L)
            scope.runCurrent()
            assertEquals(EntitlementState.Checking, port.entitlementState.value)

            scope.advanceTimeBy(10L * 60L * 1000L)
            scope.runCurrent()
            assertEquals(EntitlementState.Error, port.entitlementState.value)
        }

    @Test
    fun `downstream denial cancels in-flight check and routes correctly`() =
        runTest {
            val scope = TestScope(StandardTestDispatcher(testScheduler))
            val pending = CompletableDeferred<HttpsCallableResult>()
            every { callable.call(any()) } returns pending.asTask()
            graceStore.entries["alice"] = CachedEntitlement(NOW, FUTURE_EXPIRY)
            val port = createPort(scope)
            port.routeEvents.test {
                signIn("alice")
                assertEquals(EntitlementState.Checking, port.entitlementState.value)

                port.reportEntitlementDenial(EntitlementDenial.SubscriptionRequired)
                assertEquals(EntitlementRouteTarget.Subscribe, awaitItem())
                assertEquals(EntitlementState.NotEntitled, port.entitlementState.value)
                assertNull(graceStore.entries["alice"])

                pending.complete(callableResult(mapOf("entitled" to true, "expiryTimeMillis" to FUTURE_EXPIRY)))
                scope.runCurrent()
                assertEquals(EntitlementState.NotEntitled, port.entitlementState.value)
                assertNull(graceStore.entries["alice"])

                port.reportEntitlementDenial(EntitlementDenial.Unauthenticated)
                assertEquals(EntitlementRouteTarget.SignIn, awaitItem())
                assertEquals(EntitlementState.SignedOut, port.entitlementState.value)
                cancelAndIgnoreRemainingEvents()
            }
        }

    private companion object {
        const val NOW = 1_700_000_000_000L
        const val FUTURE_EXPIRY = 1_800_000_000_000L
    }
}
