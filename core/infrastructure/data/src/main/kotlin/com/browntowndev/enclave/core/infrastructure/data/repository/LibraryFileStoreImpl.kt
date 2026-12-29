package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import com.browntowndev.enclave.application.port.repository.LibraryFileStorePort
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [LibraryFileStorePort] over [EncryptedMediaFileStore] (ENC-1091):
 * CAC artifact bytes land vault-encrypted under filesDir with a
 * deterministic name derived by the caller (content-hash prefix plus
     * sanitized basename), so a retry overwrites the same encrypted file
     * instead of leaking a fresh copy per attempt.
 * A locked vault throws from the store; nothing is acked upstream.
 */
@Singleton
class LibraryFileStoreImpl
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val mediaStore: EncryptedMediaFileStore,
    ) : LibraryFileStorePort {
        override suspend fun storeEncrypted(
            bytes: ByteArray,
            fileName: String,
        ): String =
            withContext(Dispatchers.IO) {
                val safeName = sanitizeFileName(fileName)
                val file = File(context.filesDir, "cac_$safeName")
                mediaStore.writeEncryptedOrThrow(file, bytes)
                "file://${file.absolutePath}"
            }

        override suspend fun discard(uri: String) {
            withContext(Dispatchers.IO) {
                val path = uri.removePrefix("file://")
                val file = File(path)
                val canonicalDir = context.filesDir.canonicalPath
                if (file.canonicalPath.startsWith(canonicalDir) && file.exists()) file.delete()
            }
        }

        private fun sanitizeFileName(fileName: String): String {
            val base = fileName.substringAfterLast('/').substringAfterLast('\\')
            val cleaned = base.replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.')
            return cleaned.ifBlank { "artifact" }
        }
    }
