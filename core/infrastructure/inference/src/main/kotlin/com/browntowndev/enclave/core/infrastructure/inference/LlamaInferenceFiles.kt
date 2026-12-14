package com.browntowndev.enclave.core.infrastructure.inference

import android.content.Context
import com.browntowndev.enclave.application.media.EncryptedMediaFileCipher
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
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
        cryptoManager: CryptoManagerPort,
        private val loggingPort: LoggingPort,
    ) : LlamaInferenceFiles {

        // ENC-356 slice C: downscaling reads encrypted-at-rest files through
        // the byte cipher; locked/corrupt yields null and the downscaler
        // fails closed instead of decoding ciphertext.
        private val mediaCipher = EncryptedMediaFileCipher(cryptoManager)
        override fun modelPath(filename: String): String {
            // Match ModelFileScanner's directory choice.
            val modelsDirectory = File(context.getExternalFilesDir(null), "models")
            return File(modelsDirectory, filename).absolutePath
        }

        override suspend fun downscaleImage(uri: String): String =
            ImageDownscaler.downscaleToTempFile(
                context,
                uri,
                loggingPort = loggingPort,
                decryptBytes = { stored ->
                    (mediaCipher.decryptStored(stored) as? MediaFileReadResult.Ok)?.bytes
                },
            )

        override fun isTemporaryImage(file: File): Boolean = file.parentFile?.name == context.cacheDir.name
    }
