package com.browntowndev.enclave.application.port.download

import com.browntowndev.enclave.domain.model.download.DownloadedModelPath

/**
 * Verifies local model files on disk before passing file paths to native parsers (`llama.cpp`, LiteRT).
 * File hashing stays behind this port: the streamed file digest is computed
 * by the infrastructure implementation, never in domain/application (ENC-1024).
 */
interface ModelFileIntegrityVerifierPort {
    fun verifyFile(
        filePath: DownloadedModelPath,
        expectedSha256: String,
        expectedSizeInBytes: Long? = null,
    )
}
