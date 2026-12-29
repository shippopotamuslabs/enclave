package com.browntowndev.enclave.domain.model.cac

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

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

/** Staged state migrations (CAC-100 order: drops, renames, defaults). */
data class CacStateMigrations(
    val renames: Map<String, String> = emptyMap(),
    val drops: List<String> = emptyList(),
    val defaults: Map<String, JsonElement> = emptyMap(),
)

/** A CAC-100-valid manifest: root exact-match `outbox-manifest.json` only. */
data class CacOutboxManifest(
    val items: List<CacOutboxManifestItem>,
) {
    fun itemFor(filename: String): CacOutboxManifestItem? = items.firstOrNull { it.filename == filename }
}

/**
 * Strict CAC-100 manifest validation (ENC-1091). Rejects unknown keys
 * anywhere (including tenant fields), duplicate filenames or
 * replaces_item_id values, `__proto__` keys, self-renames, duplicate
 * rename targets, rename sources also listed in drops, and rename
 * chains/cycles. Returns null on any violation or malformed JSON; the
 * caller decides whether that blocks ingest (ENC-1093 owns tool-facing
 * strictness, ENC-1091 ingests files without manifest metadata).
 */
object CacOutboxManifestPolicy {
    const val MANIFEST_FILENAME: String = "outbox-manifest.json"
    const val VERSION: Int = 1

    private val rootKeys = setOf("version", "items")
    private val itemKeys = setOf("filename", "replaces_item_id", "schema_version", "schema_hash", "migrations")
    private val migrationKeys = setOf("renames", "drops", "defaults")
    private val json = Json { ignoreUnknownKeys = false }

    fun parse(text: String): CacOutboxManifest? {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
        val version = (root?.get("version") as? JsonPrimitive)?.content?.toIntOrNull()
        val itemsArray = root?.get("items") as? JsonArray
        val parsedItems = itemsArray?.map { parseItem(it) }
        val filenames = parsedItems?.mapNotNull { it?.filename }.orEmpty()
        val replacesIds = parsedItems?.mapNotNull { it?.replacesItemId }.orEmpty()
        val valid =
            root != null &&
                validManifestKeys(root, rootKeys) &&
                version == VERSION &&
                parsedItems != null &&
                parsedItems.none { it == null } &&
                filenames.toSet().size == filenames.size &&
                replacesIds.toSet().size == replacesIds.size
        return if (valid) CacOutboxManifest(parsedItems.orEmpty().filterNotNull()) else null
    }

    private fun parseItem(element: JsonElement): CacOutboxManifestItem? {
        val obj = element as? JsonObject
        val filename = obj?.let { stringValue(it["filename"]) }
        val migrationsElement = obj?.get("migrations")
        val migrationsPresent = migrationsElement != null && migrationsElement !is JsonNull
        val migrations = if (migrationsPresent) migrationsElement?.let { parseMigrations(it) } else null
        val migrationsInvalid = migrationsPresent && migrations == null
        val valid = obj != null && validManifestKeys(obj, itemKeys) && !filename.isNullOrBlank() && !migrationsInvalid
        return if (valid) {
            CacOutboxManifestItem(
                filename = filename.orEmpty(),
                replacesItemId = stringValue(obj?.get("replaces_item_id")),
                schemaVersion = (obj?.get("schema_version") as? JsonPrimitive)?.content?.toIntOrNull(),
                schemaHash = stringValue(obj?.get("schema_hash")),
                migrations = migrations,
            )
        } else {
            null
        }
    }

    private fun parseMigrations(element: JsonElement): CacStateMigrations? {
        val obj = element as? JsonObject
        val renames = obj?.let { parseRenames(it["renames"]) }
        val drops = obj?.let { parseDrops(it["drops"]) }
        val defaults = obj?.let { parseDefaults(it["defaults"]) }
        val renameDropped = renames != null && drops != null && renames.keys.any { it in drops }
        val valid =
            obj != null && validManifestKeys(obj, migrationKeys) && renames != null && drops != null &&
                defaults != null && !renameDropped
        return if (valid) {
            CacStateMigrations(renames = renames.orEmpty(), drops = drops.orEmpty(), defaults = defaults.orEmpty())
        } else {
            null
        }
    }

    private fun parseRenames(element: JsonElement?): Map<String, String>? {
        if (element == null || element is JsonNull) return emptyMap()
        val obj = element as? JsonObject ?: return null
        var acc: Map<String, String>? = emptyMap()
        for ((source, targetElement) in obj) {
            acc = putRename(acc, obj.keys, source, stringValue(targetElement))
        }
        return acc
    }

    private fun putRename(
        acc: Map<String, String>?,
        allSources: Set<String>,
        source: String,
        target: String?,
    ): Map<String, String>? {
        val invalid =
            acc == null || isInvalidRenameName(source, target) || isConflictingRename(source, target, acc, allSources)
        return if (invalid || target == null) null else acc + (source to target)
    }

    private fun isInvalidRenameName(
        source: String,
        target: String?,
    ): Boolean {
        val blank = source.isBlank() || target.isNullOrBlank()
        val forbidden = source == FORBIDDEN_KEY || target == FORBIDDEN_KEY
        return blank || forbidden
    }

    private fun isConflictingRename(
        source: String,
        target: String?,
        acc: Map<String, String>?,
        allSources: Set<String>,
    ): Boolean {
        val selfRename = source == target
        val duplicateTarget = target != null && acc != null && target in acc.values
        val chained = target != null && target in allSources
        return selfRename || duplicateTarget || chained
    }

    private fun parseDrops(element: JsonElement?): List<String>? {
        if (element == null || element is JsonNull) return emptyList()
        val array = element as? JsonArray ?: return null
        val out = array.map { stringValue(it) }
        return if (out.any { it == null || it.isBlank() || it == FORBIDDEN_KEY }) null else out.filterNotNull()
    }

    private fun parseDefaults(element: JsonElement?): Map<String, JsonElement>? {
        if (element == null || element is JsonNull) return emptyMap()
        val obj = element as? JsonObject ?: return null
        return if (obj.keys.any { it == FORBIDDEN_KEY }) null else obj.toMap()
    }
}

private const val FORBIDDEN_KEY: String = "__proto__"

private fun validManifestKeys(
    obj: JsonObject,
    allowed: Set<String>,
): Boolean = allowed.containsAll(obj.keys) && obj.keys.none { it == FORBIDDEN_KEY }

private fun stringValue(element: JsonElement?): String? =
    (element as? JsonPrimitive)?.takeIf { it.isString }?.content
