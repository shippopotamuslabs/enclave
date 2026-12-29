package com.browntowndev.enclave.core.infrastructure.data.entitlement

import android.content.Context
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.infrastructure.data.remote.callablePayloadMap
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.entitlement.EntitlementDenial
import com.browntowndev.enclave.domain.model.entitlement.EntitlementRouteTarget
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.entitlement.routeForEntitlementDenial
import com.browntowndev.enclave.domain.util.Clock
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Callable-backed [EntitlementPort]. Calls `checkEntitlement` once per sign-in
 * (or explicit [retry]) with a bounded timeout, persists entitled verdicts in
 * [EntitlementGraceStore], and falls back to a valid cached verdict on failure
 * or timeout. Only when no valid cached verdict exists does a failure enter
 * [EntitlementState.Error]. Failures never surface as [EntitlementState.NotEntitled].
 */
@Singleton
class FirebaseEntitlementPort
    @Inject
    constructor(
        private val deps: EntitlementCheckDeps,
        private val clock: Clock,
        private val graceStore: EntitlementGraceStore,
    ) : EntitlementPort {
        private val firebaseAuth: FirebaseAuth get() = deps.firebaseAuth
        private val functionsProvider: () -> FirebaseFunctions get() = deps.functionsProvider
        private val context: Context get() = deps.context
        private val externalScope: CoroutineScope get() = deps.externalScope

        private val _entitlementState = MutableStateFlow<EntitlementState>(EntitlementState.SignedOut)
        override val entitlementState: StateFlow<EntitlementState> = _entitlementState.asStateFlow()

        private val routeEventChannel = Channel<EntitlementRouteTarget>(Channel.BUFFERED)
        override val routeEvents: Flow<EntitlementRouteTarget> = routeEventChannel.receiveAsFlow()

        private val stateLock = Any()
        private var currentUid: String? = null
        private var checkJob: Job? = null
        private var checkGeneration = 0L

        init {
            if (FirebaseAvailability.isConfigBacked(context)) {
                firebaseAuth.addAuthStateListener { auth -> onAuthChanged(auth.currentUser?.uid) }
                onAuthChanged(firebaseAuth.currentUser?.uid)
            }
        }

        override fun retry(): Unit {
            val uid = synchronized(stateLock) { currentUid } ?: return
            startCheck(uid)
        }

        override fun reportEntitlementDenial(denial: EntitlementDenial): Unit {
            val uid = firebaseAuth.currentUser?.uid
            val target = routeForEntitlementDenial(denial, isAuthenticated = uid != null)
            cancelActiveCheck()
            when (target) {
                EntitlementRouteTarget.Subscribe -> {
                    uid?.let(graceStore::clear)
                    _entitlementState.value = EntitlementState.NotEntitled
                }
                EntitlementRouteTarget.SignIn -> _entitlementState.value = EntitlementState.SignedOut
            }
            routeEventChannel.trySend(target)
        }

        private fun onAuthChanged(uid: String?) {
            val priorJob: Job?
            synchronized(stateLock) {
                currentUid = uid
                if (uid == null) {
                    checkGeneration++
                    priorJob = checkJob
                    checkJob = null
                    _entitlementState.value = EntitlementState.SignedOut
                } else {
                    priorJob = null
                }
            }
            if (uid == null) {
                priorJob?.cancel()
                return
            }
            startCheck(uid)
        }

        private fun cancelActiveCheck() {
            val priorJob: Job?
            synchronized(stateLock) {
                checkGeneration++
                priorJob = checkJob
                checkJob = null
            }
            priorJob?.cancel()
        }

        private fun startCheck(uid: String) {
            val priorJob: Job?
            val generation: Long
            synchronized(stateLock) {
                checkGeneration++
                generation = checkGeneration
                priorJob = checkJob
                checkJob = null
                _entitlementState.value = EntitlementState.Checking
            }
            priorJob?.cancel()
            val newJob =
                externalScope.launch {
                    val outcome = runBoundedCheck()
                    val isCurrent = synchronized(stateLock) { generation == checkGeneration && currentUid == uid }
                    if (!isCurrent) return@launch
                    applyOutcome(uid, outcome, generation)
                }
            synchronized(stateLock) {
                if (generation == checkGeneration && currentUid == uid) {
                    checkJob = newJob
                } else {
                    newJob.cancel()
                }
            }
        }

        private suspend fun runBoundedCheck(): CheckOutcome =
            try {
                val verdict = withTimeout(CHECK_TIMEOUT_MS) { fetchVerdict() }
                CheckOutcome.Success(verdict)
            } catch (timeout: TimeoutCancellationException) {
                CheckOutcome.Failure(reason = "timeout", error = timeout)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: FirebaseFunctionsException) {
                CheckOutcome.Failure(reason = "functions_${error.code.name}", error = error)
            } catch (error: Exception) {
                CheckOutcome.Failure(reason = error.javaClass.simpleName, error = error)
            }

        private suspend fun fetchVerdict(): EntitlementVerdict {
            val result =
                functionsProvider()
                    .getHttpsCallable(CALLABLE_NAME)
                    .call(emptyMap<String, Any>())
                    .await()
            val payload = callablePayloadMap(result.data, CALLABLE_NAME)
            val entitled =
                payload[FIELD_ENTITLED] as? Boolean
                    ?: throw IllegalStateException("$CALLABLE_NAME response is missing '$FIELD_ENTITLED'")
            val expiry = (payload[FIELD_EXPIRY_TIME_MILLIS] as? Number)?.toLong()
            return EntitlementVerdict(entitled = entitled, expiryTimeMillis = expiry)
        }

        // A grace-store failure must not wedge the state in Checking. Land on
        // Error for the current generation. Cancellation still propagates.
        private fun applyOutcome(
            uid: String,
            outcome: CheckOutcome,
            generation: Long,
        ) {
            try {
                when (outcome) {
                    is CheckOutcome.Success -> applyVerdict(uid, outcome.verdict)
                    is CheckOutcome.Failure -> applyFallback(uid, outcome.reason, outcome.error)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                DebugLog.w(
                    TAG,
                    "checkEntitlement outcome application failed (${error.javaClass.simpleName}); entering Error",
                )
                val stillCurrent =
                    synchronized(stateLock) { generation == checkGeneration && currentUid == uid }
                if (stillCurrent) {
                    _entitlementState.value = EntitlementState.Error
                }
            }
        }

        private fun applyVerdict(
            uid: String,
            verdict: EntitlementVerdict,
        ) {
            if (verdict.entitled) {
                graceStore.write(
                    uid = uid,
                    cachedAtMillis = clock.currentTimeMillis(),
                    expiryTimeMillis = verdict.expiryTimeMillis,
                )
                _entitlementState.value = EntitlementState.Entitled(expiryTimeMillis = verdict.expiryTimeMillis)
            } else {
                graceStore.clear(uid)
                _entitlementState.value = EntitlementState.NotEntitled
            }
        }

        private fun applyFallback(
            uid: String,
            reason: String,
            error: Exception,
        ) {
            val now = clock.currentTimeMillis()
            val usableCached =
                graceStore.read(uid)?.takeIf { cached ->
                    (cached.expiryTimeMillis == null || cached.expiryTimeMillis > now) &&
                        (now - cached.cachedAtMillis) in 0L..FALLBACK_WINDOW_MILLIS
                }
            if (usableCached != null) {
                DebugLog.i(
                    TAG,
                    "checkEntitlement failed ($reason: ${error.message.orEmpty()}); admitting on cached verdict",
                )
                _entitlementState.value = EntitlementState.Entitled(expiryTimeMillis = usableCached.expiryTimeMillis)
            } else {
                DebugLog.w(
                    TAG,
                    "checkEntitlement failed ($reason: ${error.message.orEmpty()}) with no valid cached verdict",
                )
                _entitlementState.value = EntitlementState.Error
            }
        }

        private data class EntitlementVerdict(
            val entitled: Boolean,
            val expiryTimeMillis: Long?,
        )

        private sealed interface CheckOutcome {
            data class Success(
                val verdict: EntitlementVerdict,
            ) : CheckOutcome

            data class Failure(
                val reason: String,
                val error: Exception,
            ) : CheckOutcome
        }

        companion object {
            internal const val CALLABLE_NAME = "checkEntitlement"
            internal const val CHECK_TIMEOUT_MS = 10_000L
            internal const val FALLBACK_WINDOW_MILLIS = 7L * 24L * 60L * 60L * 1000L
            private const val FIELD_ENTITLED = "entitled"
            private const val FIELD_EXPIRY_TIME_MILLIS = "expiryTimeMillis"
            private const val TAG = "EntitlementPort"
        }
    }

class EntitlementCheckDeps
    private constructor(
        val firebaseAuth: FirebaseAuth,
        val functionsProvider: () -> FirebaseFunctions,
        val context: Context,
        val externalScope: CoroutineScope,
    ) {
        @Inject
        constructor(
            firebaseAuth: FirebaseAuth,
            functionsProvider: Provider<FirebaseFunctions>,
            @ApplicationContext context: Context,
            @ApplicationScope externalScope: CoroutineScope,
        ) : this(firebaseAuth, { functionsProvider.get() }, context, externalScope)

        constructor(
            firebaseAuth: FirebaseAuth,
            functions: FirebaseFunctions,
            context: Context,
            externalScope: CoroutineScope,
        ) : this(firebaseAuth, { functions }, context, externalScope)
    }
