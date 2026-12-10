package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort

/**
 * Test-only [ModelFileIntegrityVerifierPort] fake that records verification calls and optionally fails
 * when [failure] is set, keeping legacy unit tests with dummy non-existent file paths decoupled.
 */
class FakeModelFileIntegrityVerifier : ModelFileIntegrityVerifierPort {
    val verifiedCalls = mutableListOf<Triple<String, String, Long?>>()
    var failure: SecurityException? = null

    override fun verifyFile(
        filePath: String,
        expectedSha256: String,
        expectedSizeInBytes: Long?,
    ) {
        verifiedCalls += Triple(filePath, expectedSha256, expectedSizeInBytes)
        failure?.let { throw it }
    }
}
