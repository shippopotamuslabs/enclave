package com.browntowndev.enclave.domain.model.cac

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

/** Why saved state could not be transformed. */
enum class CacSavedStateFailure {
    MALFORMED_JSON,
    NOT_AN_OBJECT,
}

/** Outcome of applying declared migrations to one saved-state JSON text. */
sealed interface CacMigrationOutcome {
    data class Applied(
        val stateJson: String,
    ) : CacMigrationOutcome

    data class Failed(
        val reason: CacSavedStateFailure,
    ) : CacMigrationOutcome
}

/**
 * Pure declarative migration transform (ENC-1096, CAC-100 order): drops
 * remove keys, renames copy the old value onto the new key (overwriting any
 * existing value there) and delete the old key, defaults fill only absent
 * keys. Missing rename sources and drop keys are no-ops. Defaults values
 * arrive as raw JSON texts from the manifest parser.
 */
object CacSavedStateMigrator {
    private val json = Json { ignoreUnknownKeys = false }

    fun applyMigrations(
        stateJson: String,
        migrations: CacStateMigrations,
    ): CacMigrationOutcome {
        val state = parseObject(stateJson) ?: return failureFor(stateJson)
        var next: Map<String, JsonElement> = state
        for (key in migrations.drops) next = next - key
        for ((source, target) in migrations.renames) {
            val value = next[source]
            if (value != null) next = (next - source) + (target to value)
        }
        for ((key, rawDefault) in migrations.defaults) {
            if (key !in next) {
                val parsed = runCatching { json.parseToJsonElement(rawDefault) }.getOrNull()
                    ?: return CacMigrationOutcome.Failed(CacSavedStateFailure.MALFORMED_JSON)
                next = next + (key to parsed)
            }
        }
        return CacMigrationOutcome.Applied(renderObject(next))
    }

    /**
     * Fills absent keys from schema-declared defaults (ENC-1096 decision,
     * applied after migration defaults). Present keys keep their values.
     * Returns the input unchanged when it does not parse as an object.
     */
    fun fillSchemaDefaults(
        stateJson: String,
        schema: CacStateSchema,
    ): String {
        val state = parseObject(stateJson) ?: return stateJson
        var next: Map<String, JsonElement> = state
        for ((key, spec) in schema.keys) {
            if (spec.hasDefault && key !in next && spec.defaultValue != null) {
                next = next + (key to spec.defaultValue)
            }
        }
        return renderObject(next)
    }

    /** Keys of one saved-state object text; null when malformed or not an object. */
    fun keysOf(stateJson: String): Set<String>? = parseObject(stateJson)?.keys

    private fun failureFor(stateJson: String): CacMigrationOutcome.Failed {
        val parsed = runCatching { json.parseToJsonElement(stateJson) }.getOrNull()
        val reason = if (parsed == null) CacSavedStateFailure.MALFORMED_JSON else CacSavedStateFailure.NOT_AN_OBJECT
        return CacMigrationOutcome.Failed(reason)
    }

    private fun parseObject(stateJson: String): JsonObject? =
        runCatching { json.parseToJsonElement(stateJson) as? JsonObject }.getOrNull()

    private fun renderObject(entries: Map<String, JsonElement>): String =
        buildJsonObject {
            for ((key, value) in entries) put(key, value)
        }.toString()
}

