package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.port.download.HashingPort
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HashingService
    @Inject
    constructor() : HashingPort {
        override fun calculateMd5(filePath: String): String {
            val digest = MessageDigest.getInstance("MD5")
            File(filePath).inputStream().use { inputStream ->
                val buffer = ByteArray(8192)
                var bytesRead: Int
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    digest.update(buffer, 0, bytesRead)
                }
            }
            // Use java.util.Base64 (NO_WRAP equivalent)
            return Base64.getEncoder().encodeToString(digest.digest())
        }

        override fun calculateSha256(filePath: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            File(filePath).inputStream().use { inputStream ->
                val buffer = ByteArray(8192)
                var bytesRead: Int
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    digest.update(buffer, 0, bytesRead)
                }
            }
            // Use hex encoding for SHA256 (as that's what HuggingFace provides)
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
