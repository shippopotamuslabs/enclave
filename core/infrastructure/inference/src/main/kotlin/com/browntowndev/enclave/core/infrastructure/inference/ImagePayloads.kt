package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.ImagePayload
import java.io.File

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

}
