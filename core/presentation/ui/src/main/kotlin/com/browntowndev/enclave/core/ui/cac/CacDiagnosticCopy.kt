package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic

/**
 * Shared CAC diagnostic display copy (ENC-383/384): one wording for every
 * feature surface that reports connection/start failures. Presentation
 * layer only: domain carries the typed diagnostic, this maps it to words.
 * Production copy names sign-in and the gateway.
 */
fun cacDiagnosticCopy(diagnostic: CacConnectionDiagnostic): String =
    when (diagnostic) {
        CacConnectionDiagnostic.NOT_CONFIGURED -> "Sign in to use remote coding."
        CacConnectionDiagnostic.INVALID_URL -> "Remote coding could not start. Try again later."
        CacConnectionDiagnostic.UNAUTHORIZED -> "Sign-in was rejected. Sign in again and retry."
        CacConnectionDiagnostic.UNREACHABLE -> "Couldn't reach remote coding. Try again."
        CacConnectionDiagnostic.NOT_MCP_ENDPOINT -> "Remote coding could not start. Try again later."
        CacConnectionDiagnostic.TRANSPORT_IO -> "The connection dropped. Try again."
        CacConnectionDiagnostic.ENV_LIST_FAILED -> "Connected. Listing environments failed, so the picker is empty."
    }

/** Copy for a CAC transport/configuration failure, via its diagnostic. */
fun cacRemoteExceptionCopy(error: CacRemoteException): String =
    when (error) {
        is CacRemoteException.CheckpointExpired ->
            if (!error.expiresAt.isNullOrBlank()) {
                "That checkpoint expired on ${error.expiresAt}. Pick another checkpoint or start fresh."
            } else {
                "That checkpoint has expired. Pick another checkpoint or start fresh."
            }
        is CacRemoteException.CheckpointRestoreFailed ->
            error.detail?.takeIf { it.isNotBlank() }
                ?: "Couldn't restore that checkpoint. Try again or start a fresh session."
        else -> cacDiagnosticCopy(error.toConnectionDiagnostic())
    }
