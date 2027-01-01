package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitFailureOutcomeSafely
import com.browntowndev.enclave.application.usecase.library.BuildLivingDocumentEditContextUseCase
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.LivingDocumentContract
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException

/** Bounded telemetry operation for contract-write failures (ENC-1466). */
const val CAC_CONTRACT_WRITE_OPERATION: String = "cac.contract.write"

/**
 * Writes the host living-document contract into a session workspace
 * (ENC-1094) so authored HTML follows one bridge, one file, and one
 * outbox rule. Callers gate on a usable (RUNNING, not pending-stop)
 * binding; createAndBind, the PROVISIONING-to-RUNNING transition, and
 * reattach each attempt it, so a failed write heals on the next
 * transition instead of being lost. Best-effort per attempt: a failed
 * write must not fail the bind, but it is no longer silent (ENC-1466) —
 * it records a bounded telemetry failure outcome. The tool descriptions
 * point at this file, so a missing write degrades guidance until the
 * next heal point.
 */
internal class LivingContractWriter(
    private val cacSessionPort: CacSessionPort,
    private val buildLivingDocumentEditContext: BuildLivingDocumentEditContextUseCase,
    private val telemetry: Telemetry,
    private val clock: Clock,
) {
    /**
     * Edit contexts captured at bind time (ENC-1469), keyed by chat, so a
     * contract heal after the initial provisioning window expired carries
     * the replaces section instead of writing a plain contract. Process-
     * local: after process death [writeHealed] re-resolves the context for
     * the chat from its attached Library document.
     */
    private val pendingEditContexts = ConcurrentHashMap<String, LivingDocumentEditContext>()

    /** Remembers (or, for a null context, forgets) [chatId]'s bind-time edit context. */
    fun remember(
        chatId: String,
        livingDocumentContext: LivingDocumentEditContext?,
    ) {
        if (livingDocumentContext != null) {
            pendingEditContexts[chatId] = livingDocumentContext
        } else {
            pendingEditContexts.remove(chatId)
        }
    }

    /** Forgets [chatId]'s captured edit context; the session is ending. */
    fun forget(chatId: String) {
        pendingEditContexts.remove(chatId)
    }

    /**
     * Heal write (ENC-1469): the bind-time snapshot when this process created
     * the session, otherwise the context re-resolved for [chatId]. Best-
     * effort like the gate's resolution: a failure falls back to the plain
     * contract rather than failing the refresh/reattach. Cancellation
     * always propagates.
     */
    suspend fun writeHealed(
        sessionId: String,
        chatId: String,
    ) {
        write(sessionId, contextFor(chatId))
    }

    private suspend fun contextFor(chatId: String): LivingDocumentEditContext? {
        pendingEditContexts[chatId]?.let { return it }
        return try {
            buildLivingDocumentEditContext(ChatId(chatId))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort heal; see [writeHealed].
            null
        }
    }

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
                errorType = errorTypeFor(error),
                isTerminal = false,
                timestampMs = clock.currentTimeMillis(),
                onFailure = {},
            )
        }
    }

    private fun errorTypeFor(error: Throwable): OperationErrorType =
        when (error) {
            CacRemoteException.Unauthorized -> OperationErrorType.AUTH_UNAUTHENTICATED
            is CacRemoteException.Unreachable,
            is CacRemoteException.TransportIo,
            -> OperationErrorType.NETWORK_OFFLINE
            is CacRemoteException.DaemonError -> OperationErrorType.HTTP_5XX
            is CacRemoteException.SessionGone -> OperationErrorType.RESOURCE_NOT_FOUND
            CacRemoteException.InvalidUrl,
            CacRemoteException.NotMcpEndpoint,
            CacRemoteException.NotConfigured,
            -> OperationErrorType.VALIDATION_FAILED
            else -> OperationErrorType.UNKNOWN
        }
}
