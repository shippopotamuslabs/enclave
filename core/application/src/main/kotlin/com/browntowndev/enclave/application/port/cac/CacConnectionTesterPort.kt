package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult

/**
 * Candidate connection to test (ENC-387): a draft daemon URL and/or an
 * entered MCP password from the configure screen. A null or blank field
 * means "use the stored value". The password is a transient entered secret:
 * it lives only in this request on its way to the infrastructure adapter,
 * never in domain types, results, or logs (see the redacted [toString]).
 */
data class CacConnectionTestRequest(
    val url: String? = null,
    val enteredPassword: String? = null,
) {
    override fun toString(): String =
        "CacConnectionTestRequest(url=" +
            (url?.takeIf { it.isNotBlank() } ?: "<stored>") +
            ", enteredPassword=" +
            (if (enteredPassword.isNullOrBlank()) "<stored>" else "<redacted>") +
            ")"
}

/**
 * Outbound port for testing a candidate CAC daemon connection (ENC-387),
 * implemented in :core:infrastructure:data over the MCP client. Separate
 * from [CacSessionPort]: a connection test is not a session operation and
 * takes candidate credentials the stored-config session ops never see.
 *
 * Implementations return [CacConnectionTestResult.Failure] for every
 * transport/configuration failure instead of throwing; the single-attempt
 * policy (no retries) is owned by the calling use case.
 */
interface CacConnectionTesterPort {
    suspend fun testConnection(request: CacConnectionTestRequest): CacConnectionTestResult
}
