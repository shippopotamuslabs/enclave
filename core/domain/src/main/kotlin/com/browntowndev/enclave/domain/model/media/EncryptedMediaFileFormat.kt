package com.browntowndev.enclave.domain.model.media

/**
 * Binary on-disk format for media files encrypted at rest (ENC-356 slice C).
 *
 * Layout: [MAGIC] followed by the raw output of
 * [com.browntowndev.enclave.application.port.security.CryptoManagerPort.encryptBytes]
 * (12-byte IV || AES-GCM ciphertext+tag, null AAD — the same byte-blob precedent as
 * cloud-synced studio media). The magic header is what lets a reader distinguish
 * ciphertext from a pre-slice-C legacy plaintext file (raw PNG/JPEG/PDF bytes),
 * which [EncryptedMediaFileCipher] only serves while the vault is unlocked.
 *
 * AAD is deliberately null: at the raw-path read sites there is no stable Room id
 * available (chat images are addressed by file URI only), and binding AAD to the
 * filename would break on the cache-to-filesDir copy in StudioRepositoryImpl.
 */
object EncryptedMediaFileFormat {
    /** "PCEM" + version byte 1. Never collides with PNG/JPEG/GIF/WEBP/HEIC/%PDF magics. */
    val MAGIC: ByteArray = byteArrayOf(0x50, 0x43, 0x45, 0x4D, 0x01)

    fun isEncrypted(bytes: ByteArray): Boolean = bytes.size >= MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    fun withHeader(ciphertext: ByteArray): ByteArray = MAGIC + ciphertext

    /** Returns the payload after [MAGIC], or null when [bytes] is not encrypted media. */
    fun stripHeader(bytes: ByteArray): ByteArray? = if (isEncrypted(bytes)) bytes.copyOfRange(MAGIC.size, bytes.size) else null
}
