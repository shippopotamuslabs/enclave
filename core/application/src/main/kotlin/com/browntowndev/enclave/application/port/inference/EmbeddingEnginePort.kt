package com.browntowndev.enclave.application.port.inference

interface EmbeddingEnginePort {
    suspend fun getEmbedding(text: String): FloatArray

    suspend fun close()

    val maxConcurrentEmbeddings: Int
        get() = 1
}
