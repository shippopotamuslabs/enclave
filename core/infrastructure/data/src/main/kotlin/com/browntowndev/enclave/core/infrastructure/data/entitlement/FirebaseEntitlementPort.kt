package com.browntowndev.enclave.core.infrastructure.data.entitlement

import android.content.Context
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementDenial
import com.browntowndev.enclave.domain.model.entitlement.EntitlementRouteTarget
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import com.browntowndev.enclave.domain.util.Clock
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Firestore-backed [EntitlementPort]. Swaps Firestore snapshot listeners on
 * `users/{uid}/entitlement/stripe` and `users/{uid}/entitlement/override` whenever the
 * FirebaseAuth user changes, and combines the latest snapshots into [EntitlementState].
 *
 * Listener errors surface as [EntitlementState.Checking] only until the first
 * resolved reading; after that the last resolved state stands and listeners
 * stay attached so the next good snapshot recovers. A positive
 * [EntitlementState.Entitled] reading seeds the per-uid grace cache, so an
 * offline launch inside the grace window enters as entitled; a positive
 * [EntitlementState.NotEntitled] reading clears it. Dark builds (no
 * config-backed Firebase app) stay [EntitlementState.SignedOut] without
 * touching Firestore.
 */
// ENC-943 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
@Suppress("LongParameterList")
@Singleton
class FirebaseEntitlementPort
    private constructor(
        private val firebaseAuth: FirebaseAuth,
        private val firestoreProvider: () -> FirebaseFirestore,
        @ApplicationContext private val context: Context,
        @ApplicationScope private val externalScope: CoroutineScope,
        private val clock: Clock,
        @param:InternalTelemetryLogging private val loggingPort: LocalLoggingPort,
        private val graceStore: EntitlementGraceStore,
        private val monotonicClock: MonotonicClock,
    ) : EntitlementPort {
        @Inject
        constructor(
            firebaseAuth: FirebaseAuth,
            firestoreProvider: javax.inject.Provider<FirebaseFirestore>,
            @ApplicationContext context: Context,
            @ApplicationScope externalScope: CoroutineScope,
            clock: Clock,
            @InternalTelemetryLogging loggingPort: LocalLoggingPort,
            graceStore: EntitlementGraceStore,
            monotonicClock: MonotonicClock,
        ) : this(
            firebaseAuth = firebaseAuth,
            firestoreProvider = { firestoreProvider.get() },
            context = context,
            externalScope = externalScope,
            clock = clock,
            loggingPort = loggingPort,
            graceStore = graceStore,
            monotonicClock = monotonicClock,
        )

        constructor(
            firebaseAuth: FirebaseAuth,
            firestore: FirebaseFirestore,
            context: Context,
            externalScope: CoroutineScope,
            clock: Clock,
            loggingPort: LocalLoggingPort,
            graceStore: EntitlementGraceStore,
            monotonicClock: MonotonicClock,
        ) : this(
            firebaseAuth = firebaseAuth,
            firestoreProvider = { firestore },
            context = context,
            externalScope = externalScope,
            clock = clock,
            loggingPort = loggingPort,
            graceStore = graceStore,
            monotonicClock = monotonicClock,
        )

        private val firestore: FirebaseFirestore
            get() = firestoreProvider()

        companion object {
            private const val TAG = "EntitlementPort"
        }

        private val _entitlementState = MutableStateFlow<EntitlementState>(EntitlementState.Checking)
        override val entitlementState: StateFlow<EntitlementState> = _entitlementState.asStateFlow()

        override val routeEvents: Flow<EntitlementRouteTarget> = emptyFlow()

        override fun retry(): Unit = Unit

        override fun reportEntitlementDenial(denial: EntitlementDenial): Unit = Unit

        private var stripeRegistration: ListenerRegistration? = null
        private var overrideRegistration: ListenerRegistration? = null
        private var stripeLoaded = false
        private var overrideLoaded = false
        private var stripeData: Map<String, Any?>? = null
        private var overrideData: Map<String, Any?>? = null
        private var currentUid: String? = null
        private var resolved = false
        private var revalidationJob: Job? = null
        private var revalidationGeneration = 0L

        init {
            if (!FirebaseAvailability.isConfigBacked(context)) {
                _entitlementState.value = EntitlementState.SignedOut
            } else {
                externalScope.launch {
                    firebaseAuth.addAuthStateListener { auth ->
                        onAuthChanged(auth.currentUser?.uid)
                    }
                }
            }
        }

        private fun publish(
            state: EntitlementState,
            resolvedValue: Boolean,
        ) {
            resolved = resolvedValue
            _entitlementState.value = state
        }

        private fun onListenerError(message: String) {
            loggingPort.warning(TAG, message)
            if (!resolved) publish(EntitlementState.Checking, resolvedValue = false)
        }

        private fun cancelRevalidation() {
            revalidationGeneration++
            revalidationJob?.cancel()
            revalidationJob = null
        }

        private fun onAuthChanged(uid: String?) {
            stripeRegistration?.remove()
            overrideRegistration?.remove()
            stripeRegistration = null
            overrideRegistration = null
            stripeLoaded = false
            overrideLoaded = false
            stripeData = null
            overrideData = null
            currentUid = uid
            cancelRevalidation()
            if (uid == null) {
                publish(EntitlementState.SignedOut, resolvedValue = false)
                return
            }
            seedFromGraceCache(uid)
            val entitlement = firestore.collection("users").document(uid).collection("entitlement")
            stripeRegistration =
                entitlement.document(STRIPE_DOC_ID).addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        onListenerError("Stripe entitlement listener error; staying recoverable")
                        return@addSnapshotListener
                    }
                    if (snapshot?.metadata?.isFromCache == true) return@addSnapshotListener
                    stripeData = snapshot?.data
                    stripeLoaded = true
                    recompute()
                }
            overrideRegistration =
                entitlement.document(OVERRIDE_DOC_ID).addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        onListenerError("Override entitlement listener error; staying recoverable")
                        return@addSnapshotListener
                    }
                    if (snapshot?.metadata?.isFromCache == true) return@addSnapshotListener
                    overrideData = snapshot?.data
                    overrideLoaded = true
                    recompute()
                }
        }

        private fun seedFromGraceCache(uid: String) {
            val now = clock.currentTimeMillis()
            val cached =
                EntitlementGrace.validEntitlement(
                    cached = graceStore.read(uid),
                    nowMillis = now,
                    monotonicNowMillis = monotonicClock.elapsedRealtimeMillis(),
                )
            if (cached != null) {
                publish(EntitlementState.Entitled(expiryTimeMillis = cached.expiryTimeMillis), resolvedValue = true)
                scheduleRevalidation(uid = uid, cached = cached, nowMillis = now)
            } else {
                publish(EntitlementState.Checking, resolvedValue = false)
            }
        }

        private fun scheduleRevalidation(
            uid: String,
            cached: CachedEntitlement,
            nowMillis: Long,
        ) {
            val generation = ++revalidationGeneration
            val windowEnd = cached.cachedAtMillis + EntitlementGrace.WINDOW_MILLIS
            val deadline = minOf(windowEnd, cached.expiryTimeMillis ?: windowEnd)
            val waitMillis = (deadline - nowMillis).coerceAtLeast(0L)
            revalidationJob =
                externalScope.launch {
                    delay(waitMillis)
                    if (generation != revalidationGeneration) return@launch
                    val stillValid =
                        EntitlementGrace.validEntitlement(
                            cached = graceStore.read(uid),
                            nowMillis = clock.currentTimeMillis(),
                            monotonicNowMillis = monotonicClock.elapsedRealtimeMillis(),
                        )
                    if (stillValid == null && currentUid == uid) {
                        publish(EntitlementState.Checking, resolvedValue = false)
                    }
                }
        }

        private fun recompute() {
            if (!stripeLoaded || !overrideLoaded) return
            val now = clock.currentTimeMillis()
            val state =
                mapEntitlementState(
                    stripeData = stripeData,
                    overrideData = overrideData,
                    nowMillis = now,
                )
            cancelRevalidation()
            publish(state, resolvedValue = true)
            val uid = currentUid ?: return
            if (state is EntitlementState.Entitled) {
                graceStore.write(
                    uid = uid,
                    cachedAtMillis = now,
                    expiryTimeMillis = state.expiryTimeMillis,
                    monotonicMillis = monotonicClock.elapsedRealtimeMillis(),
                )
            } else if (state is EntitlementState.NotEntitled) {
                graceStore.clear(uid)
            }
        }
    }
