package com.browntowndev.enclave.application.usecase.content

import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.content.UserContentEnrollResult
import com.browntowndev.enclave.application.port.content.UserContentException
import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitFailureOutcomeSafely
import com.browntowndev.enclave.application.telemetry.emitSuccessOutcomeSafely
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.typedSignalOperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Bounded operation name recorded for startup enroll outcomes (ENC-1386). */
const val USER_CONTENT_ENROLL_OPERATION: String = "user_content.enroll"

/** Default enroll attempts per sign-in before the outcome is recorded as a failure. */
internal const val DEFAULT_MAX_ENROLL_ATTEMPTS: Int = 3

/** Default pause between enroll attempts within one sign-in. */
internal const val DEFAULT_ENROLL_RETRY_DELAY_MS: Long = 1_000L

/**
 * Startup enroll (ENC-1386): observes auth state for the lifetime of [scope]
 * and enrolls user content once per sign-in. Enrollment is idempotent
 * server-side and fail-open here: every failure is recorded through
 * [Telemetry] and swallowed so existing flows continue.
 *
 * The uid is marked attempted only when enroll returns Enrolled. Failed,
 * throwing, and NotSignedIn outcomes retry a bounded number of times inside
 * the attempt; success is recorded once, and a final Failed/exception outcome
 * is recorded once after retries run out. NotSignedIn records nothing.
 */
class ObserveUserContentEnrollUseCase
    internal constructor(
        private val authManager: AuthManagerPort,
        private val userContentPort: UserContentPort,
        private val telemetry: Telemetry,
        private val clock: Clock,
        private val maxEnrollAttempts: Int = DEFAULT_MAX_ENROLL_ATTEMPTS,
        private val enrollRetryDelayMs: Long = DEFAULT_ENROLL_RETRY_DELAY_MS,
    ) {
        @Inject
        constructor(
            authManager: AuthManagerPort,
            userContentPort: UserContentPort,
            telemetry: Telemetry,
            clock: Clock,
        ) : this(
            authManager = authManager,
            userContentPort = userContentPort,
            telemetry = telemetry,
            clock = clock,
            maxEnrollAttempts = DEFAULT_MAX_ENROLL_ATTEMPTS,
            enrollRetryDelayMs = DEFAULT_ENROLL_RETRY_DELAY_MS,
        )

        private var enrollAttemptedForUid: String? = null

        fun start(scope: CoroutineScope) {
            scope.launch {
                authManager.authState.collect { authState ->
                    when (authState) {
                        is AuthState.Authenticated -> onSignedIn(authState.user.uid)
                        AuthState.Unauthenticated -> enrollAttemptedForUid = null
                        AuthState.Loading -> Unit
                        is AuthState.Error -> Unit
                    }
                }
            }
        }

        /** Attempts enroll for [uid] unless enroll already succeeded for that uid. */
        internal suspend fun onSignedIn(uid: String) {
            if (enrollAttemptedForUid == uid) return
            enrollAndRecord(uid)
        }

        private suspend fun enrollAndRecord(uid: String) {
            val maxAttempts = maxOf(1, maxEnrollAttempts)
            var attempt = 0
            while (true) {
                attempt += 1
                when (val outcome = attemptEnroll()) {
                    EnrollAttemptOutcome.Enrolled -> {
                        enrollAttemptedForUid = uid
                        telemetry.emitSuccessOutcomeSafely(
                            operationName = USER_CONTENT_ENROLL_OPERATION,
                            isTerminal = false,
                            timestampMs = clock.currentTimeMillis(),
                            onFailure = {},
                        )
                        return
                    }
                    is EnrollAttemptOutcome.Failed -> {
                        if (attempt >= maxAttempts) {
                            emitFailure(outcome.errorType)
                            return
                        }
                    }
                    EnrollAttemptOutcome.NotSignedIn -> {
                        if (attempt >= maxAttempts) return
                    }
                }
                if (enrollRetryDelayMs > 0) delay(enrollRetryDelayMs)
            }
        }

        private suspend fun attemptEnroll(): EnrollAttemptOutcome =
            try {
                when (val result = userContentPort.enroll()) {
                    is UserContentEnrollResult.Enrolled -> EnrollAttemptOutcome.Enrolled
                    is UserContentEnrollResult.Failed -> EnrollAttemptOutcome.Failed(result.errorType)
                    UserContentEnrollResult.NotSignedIn -> EnrollAttemptOutcome.NotSignedIn
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                EnrollAttemptOutcome.Failed(errorTypeFor(e))
            }

        private suspend fun emitFailure(errorType: OperationErrorType) {
            telemetry.emitFailureOutcomeSafely(
                operationName = USER_CONTENT_ENROLL_OPERATION,
                errorType = errorType,
                isTerminal = false,
                timestampMs = clock.currentTimeMillis(),
                onFailure = {},
            )
        }

        private fun errorTypeFor(throwable: Throwable): OperationErrorType =
            (throwable as? UserContentException)?.errorType
                ?: typedSignalOperationErrorType(throwable)
                ?: OperationErrorType.UNKNOWN

        private sealed interface EnrollAttemptOutcome {
            data object Enrolled : EnrollAttemptOutcome

            data class Failed(
                val errorType: OperationErrorType,
            ) : EnrollAttemptOutcome

            data object NotSignedIn : EnrollAttemptOutcome
        }
    }
