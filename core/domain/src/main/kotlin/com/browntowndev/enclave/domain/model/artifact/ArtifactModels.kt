package com.browntowndev.enclave.domain.model.artifact

/**
 * Represents the standard MIME types supported by the system.
 */
enum class MimeType(
    val value: String,
) {
    PDF("application/pdf"),
    MARKDOWN("text/markdown"),
    PLAIN_TEXT("text/plain"),
    WORD("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    EXCEL("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    POWERPOINT("application/vnd.openxmlformats-officedocument.presentationml.presentation"),
}

/**
 * Represents the source/role of a file record.
 */
enum class FileSource {
    GENERATED,
    ATTACHMENT,
}

/**
 * One persisted Library document shown as a card on its originating chat
 * message (ENC-1277 card surface). Documents reach the Library as real
 * files (CAC delivery, ENC-1357 ingest); this row is their chat-side view.
 */
data class ArtifactGenerationRequest(
    /** Stable identifier for the artifact row in storage (the LibraryItem id). */
    val artifactId: String,
    val title: String,
    /**
     * Stored Library preview state (ENC-1089), populated only when this row was
     * read back from a persisted LibraryItem. Null on live rows that were
     * never persisted.
     */
    val storedPreview: StoredArtifactPreview? = null,
)

/** Preview state stored on the persisted LibraryItem row for one artifact (ENC-1089). */
data class StoredArtifactPreview(
    val mimeType: String,
    val previewUri: String? = null,
    val extractedText: String? = null,
    val sizeBytes: Long = 0L,
    val modifiedAtMillis: Long = 0L,
    /** Page previews (PDF, HTML, Office twins) letterbox whole in square cards (ENC-1277). */
    val fitPreview: Boolean = false,
    /** The backing LibraryItem was soft-deleted (ENC-1095 chat deleted state). */
    val deleted: Boolean = false,
)
