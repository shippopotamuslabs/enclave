package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.application.media.EncryptedMediaFileCipher
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * File IO boundary for media encrypted at rest (ENC-356 slice C): chat images,
 * studio media, ephemeral studio cache, and rendered PDFs.
 *
 * Writes are always ciphertext ([EncryptedMediaFileCipher] magic + AES-GCM).
 * Reads return plaintext bytes in memory only — a decrypted copy is never written
 * back to a plaintext path. A legacy plaintext file (pre-slice-C) is migrated
 * opportunistically on first successful unlocked read: it is rewritten as
 * ciphertext via a same-directory temp file + rename, so the plaintext bytes are
 * never stranded or deleted. While locked, legacy plaintext is not served.
 *
 * Callers must invoke the blocking file methods on an IO dispatcher, except the
 * share adapter which is a user-initiated synchronous port (see its KDoc).
 */
@Singleton
class EncryptedMediaFileStore
    @Inject
    constructor(
        cryptoManager: CryptoManagerPort,
    ) {
        private val cipher = EncryptedMediaFileCipher(cryptoManager)

        fun isUnlocked(): Boolean = cipher.isUnlocked()

        fun isEncrypted(bytes: ByteArray): Boolean = cipher.isEncrypted(bytes)

        fun encryptBytes(plaintext: ByteArray): Result<ByteArray> = cipher.encrypt(plaintext)

        /** In-memory decrypt for bytes a caller already loaded. */
        fun decryptStoredBytes(stored: ByteArray): MediaFileReadResult = cipher.decryptStored(stored)

        fun writeEncrypted(
            file: File,
            plaintext: ByteArray,
        ): Result<Unit> = cipher.encrypt(plaintext).map { file.writeBytes(it) }

        /**
         * Writes ciphertext or throws the typed locked/decrypt failures used by
         * slices A/B ([EncryptionLockedException] / [DecryptFailedException]).
         * On failure nothing is written, so no plaintext bytes reach disk.
         */
        fun writeEncryptedOrThrow(
            file: File,
            plaintext: ByteArray,
        ) {
            writeEncrypted(file, plaintext).onFailure { cause ->
                if (!isUnlocked()) {
                    throw EncryptionLockedException("Encryption session locked")
                }
                throw DecryptFailedException("Failed to encrypt media file: ${file.name}", cause)
            }
        }

        /**
         * Reads [file] and returns plaintext bytes in memory. Legacy plaintext is
         * migrated to ciphertext in place on unlocked read (see class KDoc);
         * migration failure still returns the bytes and is retried on next read.
         */
        fun readDecrypted(file: File): MediaFileReadResult {
            if (!file.exists()) return MediaFileReadResult.NotFound
            val stored = file.readBytes()
            val result = cipher.decryptStored(stored)
            if (result is MediaFileReadResult.Ok && result.wasLegacyPlaintext) {
                migrateLegacyPlaintext(file, result.bytes)
            }
            return result
        }

        fun readDecryptedOrNull(file: File): ByteArray? =
            when (val result = readDecrypted(file)) {
                is MediaFileReadResult.Ok -> result.bytes
                MediaFileReadResult.NotFound -> null
                MediaFileReadResult.Locked -> throw EncryptionLockedException("Encryption session locked")
                is MediaFileReadResult.Corrupt ->
                    throw DecryptFailedException("Failed to decrypt media file: ${file.name}: ${result.message}", null)
            }

        /**
         * Copies [source] to [destination] keeping it encrypted at rest: ciphertext
         * is copied verbatim, legacy plaintext is encrypted during the copy.
         */
        fun copyToEncryptedDestination(
            source: File,
            destination: File,
        ) {
            val stored = source.readBytes()
            if (isEncrypted(stored)) {
                destination.writeBytes(stored)
            } else {
                writeEncryptedOrThrow(destination, stored)
            }
        }

        private fun migrateLegacyPlaintext(
            file: File,
            plaintext: ByteArray,
        ) {
            val ciphertext = cipher.encrypt(plaintext).getOrNull() ?: return
            val parent = file.parentFile ?: return
            val temp = File(parent, ".${file.name}.migrate-${UUID.randomUUID()}")
            try {
                temp.writeBytes(ciphertext)
                if (!temp.renameTo(file)) {
                    // Rename failed: keep the legacy plaintext byte-identical and
                    // retry migration on the next read. Never overwrite in place.
                    temp.delete()
                }
            } catch (_: Exception) {
                temp.delete()
            }
        }
    }
