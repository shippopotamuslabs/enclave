package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic

/**
 * Shared CAC diagnostic display copy (ENC-383/384): one wording for every
 * feature surface that reports connection/start failures. Presentation
 * layer only: domain carries the typed diagnostic, this maps it to words.
 * The unreachable copy names the daemon host when one can be parsed.
 */
fun cacDiagnosticCopy(
    diagnostic: CacConnectionDiagnostic,
    daemonHost: String?,
): String =
    when (diagnostic) {
        CacConnectionDiagnostic.NOT_CONFIGURED -> "Enter a daemon URL and MCP password first."
        CacConnectionDiagnostic.INVALID_URL -> "Enter a valid https address. The /mcp path gets added for you."
        CacConnectionDiagnostic.UNAUTHORIZED ->
            "MCP password rejected. Enter the CAC_MCP_PASSWORD value from the daemon configuration."
        CacConnectionDiagnostic.UNREACHABLE ->
            if (daemonHost.isNullOrBlank()) {
                "Couldn't reach the daemon. Check the address, and that the daemon is running."
            } else {
                "Couldn't reach " + daemonHost + ". Check the address, and that the daemon is running."
            }
        CacConnectionDiagnostic.NOT_MCP_ENDPOINT -> "That address answered, but it is not a CAC daemon."
        CacConnectionDiagnostic.TRANSPORT_IO -> "The connection dropped while testing. Try again."
        CacConnectionDiagnostic.ENV_LIST_FAILED -> "Connected. Listing environments failed, so the picker is empty."
    }

/** Copy for a CAC transport/configuration failure, via its diagnostic. */
fun cacRemoteExceptionCopy(
    error: CacRemoteException,
    daemonHost: String?,
): String = cacDiagnosticCopy(error.toConnectionDiagnostic(), daemonHost)
