package com.browntowndev.enclave.core.infrastructure.inference

import java.io.File
import java.io.IOException

internal class FakeLlamaInferenceFiles(
    private val modelsDirectory: File = File("models"),
) : LlamaInferenceFiles {
    override fun modelPath(filename: String): String = File(modelsDirectory, filename).absolutePath

    override suspend fun downscaleImage(uri: String): String = throw IOException("No image available for $uri")

    override fun isTemporaryImage(file: File): Boolean = false
}
