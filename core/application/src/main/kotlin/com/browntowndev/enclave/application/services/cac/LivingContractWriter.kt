package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.LivingDocumentContract
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import kotlinx.coroutines.CancellationException

/**
 * Writes the host living-document contract into a session workspace
 * (ENC-1094) so authored HTML follows one bridge, one file, and one
 * outbox rule. Callers gate on a usable (RUNNING, not pending-stop)
 * binding; createAndBind, the PROVISIONING-to-RUNNING transition, and
 * reattach each attempt it, so a failed write heals on the next
 * transition instead of being lost. Best-effort per attempt: the
 * application layer has no logger, and a failed write must not fail
 * the bind. The tool descriptions point at this file, so a missing
 * write degrades guidance until the next heal point.
 */
internal class LivingContractWriter(
    private val cacSessionPort: CacSessionPort,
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
        } catch (_: Throwable) {
            // Best-effort by design; see the class doc above.
        }
    }
}
