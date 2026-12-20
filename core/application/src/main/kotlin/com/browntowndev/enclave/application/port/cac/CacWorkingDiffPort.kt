package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult

/**
 * Sibling of [GitHubPrPort] for a coding session's unpushed working diff
 * (ENC-1070). This is daemon git state, not GitHub. Failures return typed
 * [CacWorkingDiffResult], never throw, and never carry token material.
 * Tenant identity comes from the verified session inside the adapter.
 */
interface CacWorkingDiffPort {
    suspend fun fetchWorkingDiff(sessionId: String): CacWorkingDiffResult<CacWorkingDiff>
}
