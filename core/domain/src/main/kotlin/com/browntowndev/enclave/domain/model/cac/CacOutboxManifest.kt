package com.browntowndev.enclave.domain.model.cac

/**
 * One validated `outbox/outbox-manifest.json` entry (CAC-100): the filename
 * it describes plus the living-document identity/schema metadata Enclave
 * owns. `defaults` values stay raw JSON elements; ENC-1096 applies them.
 */
data class CacOutboxManifestItem(
    val filename: String,
    val replacesItemId: String? = null,
    val schemaVersion: Int? = null,
    val schemaHash: String? = null,
    val migrations: CacStateMigrations? = null,
)

/**
 * Staged state migrations (CAC-100 order: drops, renames, defaults).
 * `defaults` values are raw JSON texts; ENC-1096 parses and applies them.
 */
data class CacStateMigrations(
    val renames: Map<String, String> = emptyMap(),
    val drops: List<String> = emptyList(),
    val defaults: Map<String, String> = emptyMap(),
)

/** A CAC-100-valid manifest: root exact-match `outbox-manifest.json` only. */
data class CacOutboxManifest(
    val items: List<CacOutboxManifestItem>,
) {
    fun itemFor(filename: String): CacOutboxManifestItem? = items.firstOrNull { it.filename == filename }
}

/** Exact-root manifest filename (CAC-100). */
object CacOutboxManifestContract {
    const val MANIFEST_FILENAME: String = "outbox-manifest.json"
}
