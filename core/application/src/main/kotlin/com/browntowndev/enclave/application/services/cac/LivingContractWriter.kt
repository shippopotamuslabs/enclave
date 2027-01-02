package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.cacFailureErrorType
import com.browntowndev.enclave.application.telemetry.emitFailureOutcomeSafely
import com.browntowndev.enclave.domain.model.cac.LivingDocumentContract
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.util.Clock
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/** Bounded telemetry operation for contract-write failures (ENC-1466). */
const val CAC_CONTRACT_WRITE_OPERATION: String = "cac.contract.write"

/**
 * Pure writer of the host living-document contract into a session
 * workspace (ENC-1094): given a session and an optional edit context
 * (read by the caller from the stored binding, ENC-1480), it writes
 * [LivingDocumentContract.fileContentFor]. Callers gate on a usable
 * (RUNNING, not pending-stop) binding; createAndBind, the
 * PROVISIONING-to-RUNNING transition, and reattach each attempt it, so
 * a failed write heals on the next transition instead of being lost.
 * Best-effort per attempt: a failed write must not fail the bind, but
 * it is no longer silent (ENC-1466) — it records a bounded telemetry
 * failure outcome. The tool descriptions point at this file, so a
 * missing write degrades guidance until the next heal point.
 */
class LivingContractWriter
    @Inject
    constructor(
        private val cacSessionPort: CacSessionPort,
        private val telemetry: Telemetry,
        private val clock: Clock,
    ) {
    suspend fun write(
        sessionId: String,
        livingDocumentContext: LivingDocumentEditContext?,
    ) {
        try {
            cacSessionPort.writeFile(
                sessionId,
                LivingDocumentContract.CONTRACT_PATH,
                LivingDocumentContract.fileContentFor(livingDocumentContext),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (error: Throwable) {
            // Best-effort by design (see class doc), but never silent (ENC-1466).
            telemetry.emitFailureOutcomeSafely(
                operationName = CAC_CONTRACT_WRITE_OPERATION,
                errorType = cacFailureErrorType(error),
                isTerminal = false,
                timestampMs = clock.currentTimeMillis(),
                onFailure = {},
            )
        }
    }
}
