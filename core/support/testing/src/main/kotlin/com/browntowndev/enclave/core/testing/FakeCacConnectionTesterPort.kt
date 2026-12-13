package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacConnectionTestRequest
import com.browntowndev.enclave.application.port.cac.CacConnectionTesterPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult

/**
 * In-memory [CacConnectionTesterPort] fake for downstream CAC tickets
 * (ENC-387): returns the seeded [nextResult] and records every request, so
 * use-case tests can assert single-attempt behavior and draft forwarding
 * without a socket server.
 */
class FakeCacConnectionTesterPort : CacConnectionTesterPort {
    val requests = mutableListOf<CacConnectionTestRequest>()

    var nextResult: CacConnectionTestResult =
        CacConnectionTestResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)

    override suspend fun testConnection(request: CacConnectionTestRequest): CacConnectionTestResult {
        requests += request
        return nextResult
    }
}
