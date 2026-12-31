package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.content.LegacyCloudDocRewritePort
import com.browntowndev.enclave.application.port.content.LegacyDocRewriteOutcome

/** Handwritten in-memory fake for [LegacyCloudDocRewritePort] with call recording (ENC-1389). */
class FakeLegacyCloudDocRewritePort : LegacyCloudDocRewritePort {
    var callCount: Int = 0
        private set

    val calls = mutableListOf<Pair<String, Int>>()

    var outcome: LegacyDocRewriteOutcome = LegacyDocRewriteOutcome(rewrittenDocs = 2, failedDocs = 0)

    var failure: Throwable? = null

    override suspend fun rewriteLegacyDocs(
        uid: String,
        maxDocs: Int,
    ): LegacyDocRewriteOutcome {
        callCount += 1
        calls += uid to maxDocs
        failure?.let { throw it }
        return outcome
    }
}
