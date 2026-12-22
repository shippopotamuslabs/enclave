package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.download.DownloadedModelPath

interface WhisperInferencePort {
    suspend fun initialize(modelPath: DownloadedModelPath)

    suspend fun transcribe(samples: FloatArray): String

    suspend fun close()
}
