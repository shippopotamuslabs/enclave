package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacWorkingDiffPort
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult

/** In-memory [CacWorkingDiffPort] fake (ENC-1070): seeded fixtures and one exclusive failure. */
class FakeCacWorkingDiffPort : CacWorkingDiffPort {
    var failure: CacWorkingDiffResult<Nothing>? = null
    var throwUnexpected: Boolean = false
    private val diffs = mutableMapOf<String, CacWorkingDiff>()

    init {
        seedDefaults()
    }

    fun seedDefaults() {
        diffs.clear()
        failure = null
        throwUnexpected = false
        seed(CacWorkingDiffFixtures.dirtyDiff)
        seed(CacWorkingDiffFixtures.cleanDiff)
        seed(CacWorkingDiffFixtures.truncatedDiff)
    }

    fun seed(diff: CacWorkingDiff) {
        diffs[diff.sessionId] = diff
    }

    override suspend fun fetchWorkingDiff(sessionId: String): CacWorkingDiffResult<CacWorkingDiff> {
        if (throwUnexpected) throw IllegalStateException("unexpected working diff failure")
        failure?.let { return it }
        val diff = diffs[sessionId] ?: return CacWorkingDiffResult.NotFound
        return CacWorkingDiffResult.Success(diff)
    }
}
