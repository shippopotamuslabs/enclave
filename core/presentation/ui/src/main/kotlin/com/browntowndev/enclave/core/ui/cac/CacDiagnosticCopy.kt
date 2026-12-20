package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic

/**
 * Shared CAC diagnostic display copy (ENC-383/384): one wording for every
 * feature surface that reports connection/start failures. Presentation
 * layer only: domain carries the typed diagnostic, this maps it to words.
 * Production copy names sign-in and the gateway. Debug daemon-host copy
 * stays only when a host is present.
 */
fun cacDiagnosticCopy(
    diagnostic: CacConnectionDiagnostic,
    daemonHost: String?,
): String =
    when (diagnostic) {
        CacConnectionDiagnostic.NOT_CONFIGURED -> "Sign in to use remote coding."
        CacConnectionDiagnostic.INVALID_URL -> "Remote coding could not start. Try again later."
        CacConnectionDiagnostic.UNAUTHORIZED -> "Sign-in was rejected. Sign in again and retry."
        CacConnectionDiagnostic.UNREACHABLE ->
            if (daemonHost.isNullOrBlank()) {
                "Couldn't reach remote coding. Try again."
            } else {
                "Couldn't reach " + daemonHost + ". Check the address, and that the daemon is running."
            }
        CacConnectionDiagnostic.NOT_MCP_ENDPOINT -> "Remote coding could not start. Try again later."
        CacConnectionDiagnostic.TRANSPORT_IO -> "The connection dropped. Try again."
        CacConnectionDiagnostic.ENV_LIST_FAILED -> "Connected. Listing environments failed, so the picker is empty."
    }

/** Copy for a CAC transport/configuration failure, via its diagnostic. */
fun cacRemoteExceptionCopy(
    error: CacRemoteException,
    daemonHost: String?,
): String = cacDiagnosticCopy(error.toConnectionDiagnostic(), daemonHost)
