package com.browntowndev.enclave.core.infrastructure.data.entitlement

import android.content.Context
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.telemetry.DecisionTracingVerbosePort
import com.browntowndev.enclave.application.port.telemetry.NoopDecisionTracingVerbosePort
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.application.telemetry.DecisionTraceLevel
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitDecisionTrace
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.infrastructure.data.remote.callablePayloadMap
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.entitlement.EntitlementDenial
import com.browntowndev.enclave.domain.model.entitlement.EntitlementRouteTarget
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.entitlement.routeForEntitlementDenial
import com.browntowndev.enclave.domain.model.telemetry.CheckTrigger
import com.browntowndev.enclave.domain.model.telemetry.DecisionDenialKind
import com.browntowndev.enclave.domain.model.telemetry.DecisionFailureReason
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.EntitlementStateKind
import com.browntowndev.enclave.domain.model.telemetry.GraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.StateTransitionCause
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.toTraceKind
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.util.UUID
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Callable-backed [EntitlementPort]. Calls `checkEntitlement` once per sign-in
 * (or explicit [retry]) with a bounded timeout, persists entitled verdicts in
 * [EntitlementGraceStore], and falls back to a valid cached verdict on failure
 * or timeout. Only when no valid cached verdict exists does a failure enter
 * [EntitlementState.Error]. Failures never surface as [EntitlementState.NotEntitled].
 * A failed check retries automatically with bounded exponential backoff
 * (ENC-1354); every state change and check outcome emits a decision trace.
 */
// ENC-1354 (LargeClass, TooManyFunctions): one cohesive check lifecycle (auth
// listener, bounded retry loop, verdict/grace application, denial routing)
// owns the state machine; splitting would scatter generation currency across
// classes. Grouping rejected for the same reason as CacSessionCoordinator.
@Suppress("LargeClass", "TooManyFunctions")
@Singleton
class FirebaseEntitlementPort
    @Inject
    constructor(
        private val deps: EntitlementCheckDeps,
        private val clock: Clock,
        private val graceStore: EntitlementGraceStore,
        private val decisionTracingVerbosePort: DecisionTracingVerbosePort = NoopDecisionTracingVerbosePort,
        // Provider breaks the Dagger cycle Telemetry -> upload scheduler ->
        // sync gate -> EntitlementPort -> this port (ENC-1354 deviation
        // from a direct Telemetry param, which does not compile in :app).
        private val telemetryProvider: Provider<Telemetry> = Provider { NoopTelemetry },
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
        private var checkingSinceMs: Long? = null

        init {
            if (FirebaseAvailability.isConfigBacked(context)) {
                firebaseAuth.addAuthStateListener { auth ->
                    onAuthChanged(auth.currentUser?.uid, CheckTrigger.AUTH_STATE)
                }
                onAuthChanged(firebaseAuth.currentUser?.uid, CheckTrigger.INIT)
            }
        }

        override fun retry(): Unit {
            val uid = synchronized(stateLock) { currentUid } ?: return
            startCheck(uid, CheckTrigger.EXPLICIT_RETRY)
        }

        override fun reportEntitlementDenial(denial: EntitlementDenial): Unit {
            val uid = firebaseAuth.currentUser?.uid
            val target = routeForEntitlementDenial(denial, isAuthenticated = uid != null)
            cancelActiveCheck()
            val routedState =
                when (target) {
                    EntitlementRouteTarget.Subscribe -> {
                        uid?.let { signedInUid ->
                            runGraceStoreSafely(
                                successTrace = baseTrace(DecisionTracePoint.GRACE_STORE).copy(
                                    graceOutcome = GraceOutcome.CLEAR_SUCCESS,
                                ),
                                block = { graceStore.clear(signedInUid) },
                            )
                        }
                        EntitlementState.NotEntitled
                    }
                    EntitlementRouteTarget.SignIn -> EntitlementState.SignedOut
                }
            transitionTo(routedState, StateTransitionCause.DENIAL)
            emitTraceDeferred(
                baseTrace(DecisionTracePoint.DENIAL_REPORTED).copy(
                    denialKind =
                        when (denial) {
                            EntitlementDenial.SubscriptionRequired -> DecisionDenialKind.SUBSCRIPTION_REQUIRED
                            EntitlementDenial.Unauthenticated -> DecisionDenialKind.UNAUTHENTICATED
                        },
                    entitlementStateKind = routedState.toTraceKind(),
                ),
            )
            routeEventChannel.trySend(target)
        }

        private fun onAuthChanged(
            uid: String?,
            trigger: CheckTrigger,
        ) {
            val priorJob: Job?
            synchronized(stateLock) {
                currentUid = uid
                if (uid == null) {
                    checkGeneration++
                    priorJob = checkJob
                    checkJob = null
                } else {
                    priorJob = null
                }
            }
            if (uid == null) {
                priorJob?.cancel()
                transitionTo(EntitlementState.SignedOut, StateTransitionCause.AUTH_SIGNED_OUT)
                return
            }
            startCheck(uid, trigger)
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

        private fun startCheck(
            uid: String,
            trigger: CheckTrigger,
        ) {
            val priorJob: Job?
            val generation: Long
            synchronized(stateLock) {
                checkGeneration++
                generation = checkGeneration
                priorJob = checkJob
                checkJob = null
            }
            priorJob?.cancel()
            transitionTo(EntitlementState.Checking, StateTransitionCause.CHECK_STARTED)
            val newJob =
                externalScope.launch {
                    runCheckLoop(uid = uid, generation = generation, initialTrigger = trigger)
                }
            synchronized(stateLock) {
                if (generation == checkGeneration && currentUid == uid) {
                    checkJob = newJob
                } else {
                    newJob.cancel()
                }
            }
        }

        private fun isCurrent(
            generation: Long,
            uid: String,
        ): Boolean = synchronized(stateLock) { generation == checkGeneration && currentUid == uid }

        /**
         * Bounded auto-retry loop (ENC-1354): each failure applies the
         * grace fallback immediately, then waits with exponential
         * backoff before the next attempt while the generation stays
         * current. Cancellation (a newer check, denial, or sign-out)
         * stops the loop.
         */
        private suspend fun runCheckLoop(
            uid: String,
            generation: Long,
            initialTrigger: CheckTrigger,
        ) {
            var attempt = 0
            var backoffMs = CHECK_RETRY_INITIAL_DELAY_MS
            while (true) {
                val trigger = if (attempt == 0) initialTrigger else CheckTrigger.AUTO_RETRY
                emitTrace(
                    baseTrace(DecisionTracePoint.CHECK_STARTED).copy(
                        trigger = trigger,
                        generation = generation,
                        retryAttempt = attempt,
                    ),
                )
                val outcome = runBoundedCheck()
                if (!isCurrent(generation, uid)) {
                    emitTrace(
                        baseTrace(DecisionTracePoint.CHECK_DISCARDED).copy(
                            trigger = trigger,
                            generation = generation,
                            retryAttempt = attempt,
                        ),
                    )
                    return
                }
                if (applyOutcome(uid = uid, outcome = outcome, generation = generation, attempt = attempt)) return
                if (attempt + 1 >= CHECK_MAX_ATTEMPTS) return
                attempt++
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(CHECK_RETRY_MAX_DELAY_MS)
                if (!isCurrent(generation, uid)) {
                    emitTrace(
                        baseTrace(DecisionTracePoint.CHECK_DISCARDED).copy(
                            trigger = CheckTrigger.AUTO_RETRY,
                            generation = generation,
                            retryAttempt = attempt,
                        ),
                    )
                    return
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
        // Returns true only when a verdict was applied (ENC-1354 retry loop).
        private suspend fun applyOutcome(
            uid: String,
            outcome: CheckOutcome,
            generation: Long,
            attempt: Int,
        ): Boolean =
            try {
                when (outcome) {
                    is CheckOutcome.Success -> {
                        emitTrace(
                            baseTrace(DecisionTracePoint.CHECK_OUTCOME).copy(
                                entitlementStateKind =
                                    if (outcome.verdict.entitled) {
                                        EntitlementState.Entitled().toTraceKind()
                                    } else {
                                        EntitlementState.NotEntitled.toTraceKind()
                                    },
                                generation = generation,
                                retryAttempt = attempt,
                            ),
                        )
                        applyVerdict(uid, outcome.verdict)
                        true
                    }
                    is CheckOutcome.Failure -> {
                        emitTrace(
                            baseTrace(DecisionTracePoint.CHECK_OUTCOME).copy(
                                failureReason = DecisionFailureReason(outcome.reason),
                                generation = generation,
                                retryAttempt = attempt,
                            ),
                        )
                        applyFallback(uid, outcome.reason, outcome.error)
                        false
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                DebugLog.w(
                    TAG,
                    "checkEntitlement outcome application failed (${error.javaClass.simpleName}); entering Error",
                )
                if (isCurrent(generation, uid)) {
                    transitionTo(EntitlementState.Error, StateTransitionCause.CHECK_FAILED)
                }
                false
            }

        /**
         * The verdict lands FIRST (ENC-1354): a grace-store write/clear
         * failure is traced and logged, never thrown, and never discards
         * a good verdict into Error.
         */
        private fun applyVerdict(
            uid: String,
            verdict: EntitlementVerdict,
        ) {
            if (verdict.entitled) {
                transitionTo(
                    EntitlementState.Entitled(expiryTimeMillis = verdict.expiryTimeMillis),
                    StateTransitionCause.VERDICT_ENTITLED,
                )
                runGraceStoreSafely(
                    successTrace = baseTrace(DecisionTracePoint.GRACE_STORE).copy(
                        graceOutcome = GraceOutcome.WRITE_SUCCESS,
                        entitlementStateKind = EntitlementStateKind.ENTITLED,
                    ),
                    successLevel = DecisionTraceLevel.VERBOSE,
                    block = {
                        graceStore.write(
                            uid = uid,
                            cachedAtMillis = clock.currentTimeMillis(),
                            expiryTimeMillis = verdict.expiryTimeMillis,
                        )
                    },
                )
            } else {
                transitionTo(EntitlementState.NotEntitled, StateTransitionCause.VERDICT_NOT_ENTITLED)
                runGraceStoreSafely(
                    successTrace = baseTrace(DecisionTracePoint.GRACE_STORE).copy(
                        graceOutcome = GraceOutcome.CLEAR_SUCCESS,
                        entitlementStateKind = EntitlementStateKind.NOT_ENTITLED,
                    ),
                    successLevel = DecisionTraceLevel.VERBOSE,
                    block = { graceStore.clear(uid) },
                )
            }
        }

        private fun applyFallback(
            uid: String,
            reason: String,
            error: Exception,
        ) {
            val now = clock.currentTimeMillis()
            val cached = graceStore.read(uid)
            emitTraceDeferred(
                baseTrace(DecisionTracePoint.GRACE_STORE).copy(
                    graceOutcome = if (cached != null) GraceOutcome.READ_HIT else GraceOutcome.READ_MISS,
                ),
                level = DecisionTraceLevel.VERBOSE,
            )
            val usableCached =
                cached?.takeIf { entry ->
                    (entry.expiryTimeMillis == null || entry.expiryTimeMillis > now) &&
                        (now - entry.cachedAtMillis) in 0L..FALLBACK_WINDOW_MILLIS
                }
            if (usableCached != null) {
                DebugLog.i(
                    TAG,
                    "checkEntitlement failed ($reason: ${error.message.orEmpty()}); admitting on cached verdict",
                )
                transitionTo(
                    EntitlementState.Entitled(expiryTimeMillis = usableCached.expiryTimeMillis),
                    StateTransitionCause.GRACE_FALLBACK,
                )
            } else {
                DebugLog.w(
                    TAG,
                    "checkEntitlement failed ($reason: ${error.message.orEmpty()}) with no valid cached verdict",
                )
                transitionTo(EntitlementState.Error, StateTransitionCause.CHECK_FAILED)
            }
        }

        /**
         * Runs one grace-store mutation without ever throwing (ENC-1354):
         * success traces at [successLevel]; failure logs and traces at
         * DECISION level with the exception simple name as the reason.
         */
        private fun runGraceStoreSafely(
            successTrace: DecisionTraceOutcome,
            successLevel: DecisionTraceLevel = DecisionTraceLevel.VERBOSE,
            block: () -> Unit,
        ) {
            try {
                block()
                emitTraceDeferred(successTrace, level = successLevel)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                DebugLog.w(TAG, "grace store mutation failed (${error.javaClass.simpleName}); keeping landed state")
                val failureOutcome =
                    if (successTrace.graceOutcome == GraceOutcome.CLEAR_SUCCESS) {
                        GraceOutcome.CLEAR_FAILURE
                    } else {
                        GraceOutcome.WRITE_FAILURE
                    }
                emitTraceDeferred(
                    successTrace.copy(
                        graceOutcome = failureOutcome,
                        failureReason = DecisionFailureReason(error.javaClass.simpleName),
                    ),
                )
            }
        }

        /**
         * The single state-assignment path (ENC-1354): every caller routes
         * through here so each actual change emits a STATE_TRANSITION
         * trace, with latency measured while leaving Checking.
         */
        private fun transitionTo(
            newState: EntitlementState,
            cause: StateTransitionCause,
        ) {
            val previous: EntitlementState
            val latencyMs: Long?
            val changed: Boolean
            synchronized(stateLock) {
                previous = _entitlementState.value
                val now = clock.currentTimeMillis()
                latencyMs =
                    if (previous == EntitlementState.Checking && newState != EntitlementState.Checking) {
                        checkingSinceMs?.let { now - it }
                    } else {
                        null
                    }
                if (newState == EntitlementState.Checking) {
                    checkingSinceMs = now
                } else if (previous == EntitlementState.Checking) {
                    checkingSinceMs = null
                }
                _entitlementState.value = newState
                changed = previous != newState
            }
            if (changed) {
                emitTraceDeferred(
                    baseTrace(DecisionTracePoint.STATE_TRANSITION).copy(
                        previousStateKind = previous.toTraceKind(),
                        entitlementStateKind = newState.toTraceKind(),
                        transitionCause = cause,
                        latencyMs = latencyMs,
                    ),
                )
            }
        }

        private fun baseTrace(point: DecisionTracePoint): DecisionTraceOutcome =
            DecisionTraceOutcome(
                eventId = TelemetryEventId(UUID.randomUUID().toString()),
                timestampMs = clock.currentTimeMillis(),
                point = point,
                surface = DecisionSurface.STARTUP_GATE,
            )

        private suspend fun emitTrace(
            event: DecisionTraceOutcome,
            level: DecisionTraceLevel = DecisionTraceLevel.DECISION,
        ) {
            telemetryProvider.get().emitDecisionTrace(
                event = event,
                level = level,
                isVerboseEnabled = { decisionTracingVerbosePort.isVerboseEnabled() },
                onFailure = { failure ->
                    DebugLog.w(TAG, "decision trace emit failed (${failure.javaClass.simpleName})")
                },
            )
        }

        private fun emitTraceDeferred(
            event: DecisionTraceOutcome,
            level: DecisionTraceLevel = DecisionTraceLevel.DECISION,
        ) {
            externalScope.launch { emitTrace(event, level) }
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
            internal const val CHECK_MAX_ATTEMPTS = 5
            internal const val CHECK_RETRY_INITIAL_DELAY_MS = 1_000L
            internal const val CHECK_RETRY_MAX_DELAY_MS = 30_000L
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
