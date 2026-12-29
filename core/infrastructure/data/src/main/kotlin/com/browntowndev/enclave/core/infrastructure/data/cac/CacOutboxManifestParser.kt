package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacOutboxManifest
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifestItem
import com.browntowndev.enclave.domain.model.cac.CacStateMigrations
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Strict CAC-100 manifest validation in the wire adapter (ENC-1091):
 * rejects unknown keys anywhere (including tenant fields), duplicate
 * filenames or replaces_item_id values, `__proto__` keys, self-renames,
 * duplicate rename targets, rename sources also listed in drops, and
 * rename chains. Typed values must be real JSON strings/numbers.
 * Returns null on any violation or malformed JSON.
 */
internal object CacOutboxManifestParser {
    private const val VERSION: Int = 1

    private val rootKeys = setOf("version", "items")
    private val itemKeys = setOf("filename", "replaces_item_id", "schema_version", "schema_hash", "migrations")
    private val migrationKeys = setOf("renames", "drops", "defaults")
    private val json = Json { ignoreUnknownKeys = false }

    fun parse(text: String): CacOutboxManifest? {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
        val version = intValue(root?.get("version"))
        val itemsArray = root?.get("items") as? JsonArray
        val parsedItems = itemsArray?.map { parseItem(it) }
        val filenames = parsedItems?.mapNotNull { it?.filename }.orEmpty()
        val replacesIds = parsedItems?.mapNotNull { it?.replacesItemId }.orEmpty()
        val valid =
            root != null &&
                validKeys(root, rootKeys) &&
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
        val replaces = stringValue(obj?.get("replaces_item_id"))
        val schemaHash = stringValue(obj?.get("schema_hash"))
        val schemaVersion = intValue(obj?.get("schema_version"))
        val migrationsElement = obj?.get("migrations")
        val migrationsPresent = migrationsElement != null && migrationsElement !is JsonNull
        val migrations = if (migrationsPresent) migrationsElement?.let { parseMigrations(it) } else null
        val migrationsInvalid = migrationsPresent && migrations == null
        val identityValid = identityFieldsValid(obj)
        val valid =
            obj != null && validKeys(obj, itemKeys) && !filename.isNullOrBlank() && !migrationsInvalid && identityValid
        return if (valid) {
            CacOutboxManifestItem(
                filename = filename.orEmpty(),
                replacesItemId = replaces,
                schemaVersion = schemaVersion,
                schemaHash = schemaHash,
                migrations = migrations,
            )
        } else {
            null
        }
    }

    private fun identityFieldsValid(obj: JsonObject?): Boolean {
        if (obj == null) return false
        val replacesOk = identityFieldBlankOk(obj, "replaces_item_id")
        val hashOk = identityFieldBlankOk(obj, "schema_hash")
        val version = intValue(obj["schema_version"])
        val versionOk = "schema_version" !in obj || (version != null && version >= 0)
        return replacesOk && hashOk && versionOk
    }

    private fun parseMigrations(element: JsonElement): CacStateMigrations? {
        val obj = element as? JsonObject
        val renames = obj?.let { parseRenames(it["renames"]) }
        val drops = obj?.let { parseDrops(it["drops"]) }
        val defaults = obj?.let { parseDefaults(it["defaults"]) }
        val renameDropped = renames != null && drops != null && renames.keys.any { it in drops }
        val valid =
            obj != null && validKeys(obj, migrationKeys) && renames != null && drops != null &&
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

    private fun parseDefaults(element: JsonElement?): Map<String, String>? {
        if (element == null || element is JsonNull) return emptyMap()
        val obj = element as? JsonObject ?: return null
        return if (obj.keys.any { it == FORBIDDEN_KEY }) null else obj.mapValues { (_, value) -> value.toString() }
    }


}

private fun stringValue(element: JsonElement?): String? =
    (element as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun intValue(element: JsonElement?): Int? {
    val primitive = element as? JsonPrimitive ?: return null
    if (primitive.isString) return null
    return primitive.content.toIntOrNull()
}

private fun validKeys(
    obj: JsonObject,
    allowed: Set<String>,
): Boolean = allowed.containsAll(obj.keys) && obj.keys.none { it == FORBIDDEN_KEY }

private fun identityFieldBlankOk(
    obj: JsonObject,
    key: String,
): Boolean = key !in obj || !stringValue(obj[key]).isNullOrBlank()

private const val FORBIDDEN_KEY: String = "__proto__"
