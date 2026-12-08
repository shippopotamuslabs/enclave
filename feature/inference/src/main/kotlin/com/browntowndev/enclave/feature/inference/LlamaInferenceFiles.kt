package com.browntowndev.enclave.feature.inference

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

interface LlamaInferenceFiles {
    fun modelPath(filename: String): String

    suspend fun downscaleImage(uri: String): String

    fun isTemporaryImage(file: File): Boolean
}

class AndroidLlamaInferenceFiles
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : LlamaInferenceFiles {
        override fun modelPath(filename: String): String {
            // Match ModelFileScanner's directory choice.
            val modelsDirectory = File(context.getExternalFilesDir(null), "models")
            return File(modelsDirectory, filename).absolutePath
        }

        override suspend fun downscaleImage(uri: String): String = ImageDownscaler.downscaleToTempFile(context, uri)

        override fun isTemporaryImage(file: File): Boolean = file.parentFile?.name == context.cacheDir.name
    }
