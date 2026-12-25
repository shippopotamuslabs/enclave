package com.browntowndev.enclave.core.infrastructure.data.entitlement

import android.content.Context
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.util.Clock
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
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
 * Listener errors surface as [EntitlementState.Unknown] only until the first
 * resolved reading; after that the last resolved state stands and listeners
 * stay attached so the next good snapshot recovers. A positive
 * [EntitlementState.Entitled] reading seeds the per-uid grace cache, so an
 * offline launch inside the grace window enters as entitled; a positive
 * [EntitlementState.NotEntitled] reading clears it. Dark builds (no
 * config-backed Firebase app) stay [EntitlementState.SignedOut] without
 * touching Firestore.
 */
// ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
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
    ) : EntitlementPort {
        @Inject
        constructor(
            firebaseAuth: FirebaseAuth,
            firestoreProvider: javax.inject.Provider<FirebaseFirestore>,
            @ApplicationContext context: Context,
            @ApplicationScope externalScope: CoroutineScope,
            clock: Clock,
            @InternalTelemetryLogging loggingPort: LocalLoggingPort,
        ) : this(
            firebaseAuth = firebaseAuth,
            firestoreProvider = { firestoreProvider.get() },
            context = context,
            externalScope = externalScope,
            clock = clock,
            loggingPort = loggingPort,
            graceStore = SharedPreferencesEntitlementGraceStore(context),
        )

        constructor(
            firebaseAuth: FirebaseAuth,
            firestore: FirebaseFirestore,
            context: Context,
            externalScope: CoroutineScope,
            clock: Clock,
            loggingPort: LocalLoggingPort,
        ) : this(
            firebaseAuth = firebaseAuth,
            firestoreProvider = { firestore },
            context = context,
            externalScope = externalScope,
            clock = clock,
            loggingPort = loggingPort,
            graceStore = SharedPreferencesEntitlementGraceStore(context),
        )

        private val firestore: FirebaseFirestore
            get() = firestoreProvider()

        companion object {
            private const val TAG = "EntitlementPort"
        }

        private val _entitlementState = MutableStateFlow<EntitlementState>(EntitlementState.Unknown)
        override val entitlementState: StateFlow<EntitlementState> = _entitlementState.asStateFlow()

        private var stripeRegistration: ListenerRegistration? = null
        private var overrideRegistration: ListenerRegistration? = null
        private var stripeLoaded = false
        private var overrideLoaded = false
        private var stripeData: Map<String, Any?>? = null
        private var overrideData: Map<String, Any?>? = null
        private var currentUid: String? = null
        private var resolved = false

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
            resolved = false
            if (uid == null) {
                _entitlementState.value = EntitlementState.SignedOut
                return
            }
            seedFromGraceCache(uid)
            val entitlement = firestore.collection("users").document(uid).collection("entitlement")
            stripeRegistration =
                entitlement.document(STRIPE_DOC_ID).addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        loggingPort.warning(TAG, "Stripe entitlement listener error; staying recoverable")
                        if (!resolved) _entitlementState.value = EntitlementState.Unknown
                        return@addSnapshotListener
                    }
                    stripeData = snapshot?.data
                    stripeLoaded = true
                    recompute()
                }
            overrideRegistration =
                entitlement.document(OVERRIDE_DOC_ID).addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        loggingPort.warning(TAG, "Override entitlement listener error; staying recoverable")
                        if (!resolved) _entitlementState.value = EntitlementState.Unknown
                        return@addSnapshotListener
                    }
                    overrideData = snapshot?.data
                    overrideLoaded = true
                    recompute()
                }
        }

        private fun seedFromGraceCache(uid: String) {
            val cached = EntitlementGrace.validEntitlement(graceStore.read(uid), clock.currentTimeMillis())
            if (cached != null) {
                resolved = true
                _entitlementState.value = EntitlementState.Entitled(expiryTimeMillis = cached.expiryTimeMillis)
            } else {
                _entitlementState.value = EntitlementState.Unknown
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
            resolved = true
            _entitlementState.value = state
            val uid = currentUid ?: return
            if (state is EntitlementState.Entitled) {
                graceStore.write(uid, now, state.expiryTimeMillis)
            } else if (state is EntitlementState.NotEntitled) {
                graceStore.clear(uid)
            }
        }
    }
