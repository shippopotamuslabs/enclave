package com.browntowndev.enclave.application.port.download

/**
 * Verifies local model files on disk before passing file paths to native parsers (`llama.cpp`, LiteRT).
 */
interface ModelFileIntegrityVerifierPort {
    fun verifyFile(
        filePath: String,
        expectedSha256: String,
        expectedSizeInBytes: Long? = null,
    )
}

