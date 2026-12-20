package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacWorkingDiffPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult

/** In-memory [CacWorkingDiffPort] fake (ENC-1070): seeded fixtures and typed failure toggles. */
class FakeCacWorkingDiffPort : CacWorkingDiffPort {
    var failWith: CacConnectionDiagnostic? = null
    var workspaceUnavailable: Boolean = false
    var noGitBaseline: Boolean = false
    private val diffs = mutableMapOf<String, CacWorkingDiff>()

    init {
        seedDefaults()
    }

    fun seedDefaults() {
        diffs.clear()
        failWith = null
        workspaceUnavailable = false
        noGitBaseline = false
        seed(CacWorkingDiffFixtures.dirtyDiff)
        seed(CacWorkingDiffFixtures.cleanDiff)
        seed(CacWorkingDiffFixtures.truncatedDiff)
    }

    fun seed(diff: CacWorkingDiff) {
        diffs[diff.sessionId] = diff
    }

    override suspend fun fetchWorkingDiff(sessionId: String): CacWorkingDiffResult<CacWorkingDiff> {
        unavailable()?.let { return it }
        val diff = diffs[sessionId] ?: return CacWorkingDiffResult.NotFound
        return CacWorkingDiffResult.Success(diff)
    }

    private fun unavailable(): CacWorkingDiffResult<Nothing>? =
        when {
            failWith != null -> CacWorkingDiffResult.Failure(requireNotNull(failWith))
            workspaceUnavailable -> CacWorkingDiffResult.WorkspaceUnavailable
            noGitBaseline -> CacWorkingDiffResult.NoGitBaseline
            else -> null
        }
}
