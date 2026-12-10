package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.ImagePayload
import com.browntowndev.enclave.domain.model.media.EncryptedMediaFileFormat
import java.io.File
import java.net.URI
import java.net.URLConnection
import java.security.MessageDigest

internal data class ImagePayloadSummary(
    val fileName: String,
    val mimeType: String,
    val byteCount: Long,
)

internal object ImagePayloads {
    fun fromUris(
        imageUris: List<String>,
        decryptBytes: ((ByteArray) -> ByteArray?)? = null,
    ): List<ImagePayload> = imageUris.map { fromUri(it, decryptBytes) }

    fun summarizeUris(
        imageUris: List<String>,
        decryptBytes: ((ByteArray) -> ByteArray?)? = null,
    ): List<ImagePayloadSummary> = imageUris.map { summarizeUri(it, decryptBytes) }

    fun validate(payload: ImagePayload) {
        require(payload.bytes.isNotEmpty()) { "Image payload is empty for ${payload.filename}" }
        require(payload.byteCount > 0) { "Image byte count is zero for ${payload.filename}" }
        require(supportedMimeTypes.contains(payload.mimeType)) {
            "Unsupported MIME type: ${payload.mimeType} for ${payload.filename}. Supported: $supportedMimeTypes"
        }
    }

    /**
     * Dumps the payload to the specified directory for debugging purposes.
     */
    fun dump(
        payload: ImagePayload,
        directory: File,
    ) {
        runCatching {
            if (!directory.exists()) directory.mkdirs()
            val extension = payload.filename.substringAfterLast(".", "bin")
            val dumpFile = File(directory, "last_image_${payload.sha256.take(8)}.$extension")
            dumpFile.writeBytes(payload.bytes)
            val metadataFile = File(directory, "${dumpFile.name}.metadata.json")
            metadataFile.writeText(
                """
                {
                  "filename": "${payload.filename}",
                  "mimeType": "${payload.mimeType}",
                  "byteCount": ${payload.byteCount},
                  "sha256": "${payload.sha256}",
                  "sourceUri": "${payload.sourceUri}"
                }
                """.trimIndent(),
            )
        }
    }

    /**
     * Strips base64 data URI patterns from message content to prevent
     * accidental base64 payload leakage in history turns sent to API providers.
     * The rehydrator already strips images, but this is a defensive guard.
     */
    fun stripBase64DataUris(content: String): String = BASE64_DATA_URI_REGEX.replace(content, "[image]")

    private val BASE64_DATA_URI_REGEX = Regex("""data:image/[^;]+;base64,[A-Za-z0-9+/=\s]+""")

    private val supportedMimeTypes =
        setOf(
            "image/png",
            "image/jpeg",
            "image/webp",
            "image/heic",
            "image/heif",
            "image/gif",
        )

    private fun fromUri(
        imageUri: String,
        decryptBytes: ((ByteArray) -> ByteArray?)? = null,
    ): ImagePayload {
        val file = File(URI(imageUri))
        require(file.exists()) { "Image file does not exist: $imageUri" }
        val bytes = resolvePlaintext(file.readBytes(), decryptBytes, imageUri)
        return ImagePayload(
            bytes = bytes,
            mimeType = detectMimeType(file, bytes),
            byteCount = bytes.size.toLong(),
            sourceUri = imageUri,
            filename = file.name,
            sha256 = calculateSha256(bytes),
        )
    }

    private fun summarizeUri(
        imageUri: String,
        decryptBytes: ((ByteArray) -> ByteArray?)? = null,
    ): ImagePayloadSummary {
        val file = File(URI(imageUri))
        require(file.exists()) { "Image file does not exist: $imageUri" }
        val bytes = resolvePlaintext(file.readBytes(), decryptBytes, imageUri)
        return ImagePayloadSummary(
            fileName = file.name,
            mimeType = detectMimeType(file, bytes),
            byteCount = bytes.size.toLong(),
        )
    }

    /**
     * ENC-356 slice C/F4: encrypted-at-rest bytes are decrypted in memory when a
     * decryptor is supplied (mime/count/sha256 then describe the plaintext).
     * Without a decryptor they are refused loudly; a decryptor returning null
     * (vault locked or corrupt) fails closed. Plaintext passes through unchanged.
     */
    private fun resolvePlaintext(
        stored: ByteArray,
        decryptBytes: ((ByteArray) -> ByteArray?)? = null,
        imageUri: String,
    ): ByteArray {
        if (!EncryptedMediaFileFormat.isEncrypted(stored)) return stored
        if (decryptBytes == null) {
            throw IllegalStateException("Encrypted image refused without a decryptor: $imageUri")
        }
        return decryptBytes(stored)
            ?: throw IllegalStateException("Encrypted image could not be decrypted (vault locked or corrupt): $imageUri")
    }

    private fun detectMimeType(
        file: File,
        bytes: ByteArray,
    ): String {
        val header = bytes.copyOf(minOf(bytes.size, 32))
        detectMimeTypeFromHeader(header, header.size)?.let { return it }
        URLConnection.guessContentTypeFromStream(java.io.ByteArrayInputStream(bytes))?.let { return it }
        return URLConnection.guessContentTypeFromName(file.name) ?: "image/jpeg"
    }

    @Suppress("ReturnCount")
    private fun detectMimeTypeFromHeader(
        header: ByteArray,
        bytesRead: Int,
    ): String? {
        if (bytesRead >= 8 && isPngSignature(header)) {
            return "image/png"
        }

        if (bytesRead >= 3 && isJpegSignature(header)) {
            return "image/jpeg"
        }

        if (bytesRead >= 6) {
            val prefix = runCatching { header.copyOfRange(0, 6).decodeToString() }.getOrNull()
            if (prefix == "GIF87a" || prefix == "GIF89a") {
                return "image/gif"
            }
        }

        if (bytesRead >= 12 &&
            runCatching { header.copyOfRange(0, 4).decodeToString() }.getOrNull() == "RIFF" &&
            runCatching { header.copyOfRange(8, 12).decodeToString() }.getOrNull() == "WEBP"
        ) {
            return "image/webp"
        }

        if (bytesRead >= 12 &&
            runCatching { header.copyOfRange(4, 8).decodeToString() }.getOrNull() == "ftyp"
        ) {
            val brand = runCatching { header.copyOfRange(8, 12).decodeToString() }.getOrNull()
            if (brand in setOf("heic", "heix", "hevc", "hevx", "mif1", "msf1")) {
                return "image/heic"
            }
        }

        return null
    }

    private fun calculateSha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private fun isPngSignature(header: ByteArray): Boolean =
        header[0] == 0x89.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0x0A.toByte()

    private fun isJpegSignature(header: ByteArray): Boolean =
        header[0] == 0xFF.toByte() &&
            header[1] == 0xD8.toByte() &&
            header[2] == 0xFF.toByte()
}
