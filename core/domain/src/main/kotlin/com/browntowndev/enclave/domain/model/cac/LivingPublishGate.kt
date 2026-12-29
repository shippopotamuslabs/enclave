package com.browntowndev.enclave.domain.model.cac

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest

/**
 * Publish-ready result of the pure gate checks (ENC-1096): the migrated,
 * schema-default-filled state JSON when a living schema applies, plus the
 * schema linkage to store on the item. [loadTestRequired] marks living
 * documents the data layer must still load-test in a real WebView.
 */
data class LivingPublishPlan(
    val migratedStateJson: String? = null,
    val schemaJson: String? = null,
    val schemaVersion: Int? = null,
    val schemaHash: String? = null,
    val loadTestRequired: Boolean = false,
)

/** Inputs for the pure publish-gate checks (ENC-1096). */
data class LivingPublishGateInput(
    val htmlText: String,
    val extraction: CacStateSchemaExtraction,
    val savedStateJson: String? = null,
    val migrations: CacStateMigrations? = null,
    val existingCarriesStateOrSchema: Boolean = false,
    val manifestSchemaVersion: Int? = null,
    val manifestSchemaHash: String? = null,
)

/** Pure-checks outcome before the data-layer WebView load test. */
sealed interface LivingPublishPrecheck {
    data class Passed(
        val plan: LivingPublishPlan,
    ) : LivingPublishPrecheck

    data class Failed(
        val reasons: List<PublishGateFailure>,
    ) : LivingPublishPrecheck
}

/**
 * Pure publish decision (ENC-1096): static single-file checks, schema
 * presence, saved-key loss, migration application, schema-default fill,
 * and declared-type validation. The WebView load test stays in the data
 * layer behind the application gate port.
 *
 * Decisions: the manifest schema hash/version win when present, otherwise
 * the version comes from the block and the hash is the SHA-256 hex digest
 * of the exact block JSON text (the publisher digest the living contract
 * names). Schema defaults fill absent keys after migration defaults. A
 * brand-new living document seeds its state from declared defaults.
 */
object LivingPublishGatePolicy {
    private val json = Json { ignoreUnknownKeys = false }

    fun check(input: LivingPublishGateInput): LivingPublishPrecheck {
        val failures = mutableListOf<PublishGateFailure>()
        failures += LivingHtmlStaticChecks.check(input.htmlText)
        val found = input.extraction as? CacStateSchemaExtraction.Found
        if (!isLiving(input, found)) return result(failures, LivingPublishPlan())
        checkSchemaPresence(input.extraction, failures)
        if (found == null) return result(failures, LivingPublishPlan())
        checkBridge(input.htmlText, failures)
        val plan = planFor(input, found, failures)
        return result(failures, plan)
    }

    private fun isLiving(
        input: LivingPublishGateInput,
        found: CacStateSchemaExtraction.Found?,
    ): Boolean = found != null || input.existingCarriesStateOrSchema || input.migrations != null || input.savedStateJson != null

    private fun checkSchemaPresence(
        extraction: CacStateSchemaExtraction,
        failures: MutableList<PublishGateFailure>,
    ) {
        when (extraction) {
            is CacStateSchemaExtraction.Found -> Unit
            is CacStateSchemaExtraction.Absent ->
                failures += PublishGateFailure(PublishGateFailureReason.SCHEMA_MISSING)
            is CacStateSchemaExtraction.Invalid ->
                failures += PublishGateFailure(PublishGateFailureReason.SCHEMA_INVALID, detail = extraction.reason.name)
        }
    }

    private fun checkBridge(
        html: String,
        failures: MutableList<PublishGateFailure>,
    ) {
        if ("CACBridge" !in html) failures += PublishGateFailure(PublishGateFailureReason.BRIDGE_NOT_REFERENCED)
    }

    private fun planFor(
        input: LivingPublishGateInput,
        found: CacStateSchemaExtraction.Found,
        failures: MutableList<PublishGateFailure>,
    ): LivingPublishPlan {
        val migrated = migratedState(input, found.schema, failures)
        return LivingPublishPlan(
            migratedStateJson = migrated,
            schemaJson = found.blockJson,
            schemaVersion = input.manifestSchemaVersion ?: found.schema.version,
            schemaHash = input.manifestSchemaHash ?: schemaDigest(found.blockJson),
            loadTestRequired = true,
        )
    }

    private fun migratedState(
        input: LivingPublishGateInput,
        schema: CacStateSchema,
        failures: MutableList<PublishGateFailure>,
    ): String? {
        val savedJson = input.savedStateJson
        if (savedJson == null) {
            val seeded = CacSavedStateMigrator.fillSchemaDefaults("{}", schema)
            validateStateText(seeded, schema, failures)
            return seeded
        }
        val savedKeys = CacSavedStateMigrator.keysOf(savedJson)
        if (savedKeys == null) {
            failures += PublishGateFailure(PublishGateFailureReason.STATE_NOT_OBJECT)
            return null
        }
        checkKeyLoss(savedKeys, input, schema, failures)
        val migrations = input.migrations ?: CacStateMigrations()
        val applied = CacSavedStateMigrator.applyMigrations(savedJson, migrations)
        if (applied !is CacMigrationOutcome.Applied) return null
        val filled = CacSavedStateMigrator.fillSchemaDefaults(applied.stateJson, schema)
        validateStateText(filled, schema, failures)
        return filled
    }

    private fun checkKeyLoss(
        savedKeys: Set<String>,
        input: LivingPublishGateInput,
        schema: CacStateSchema,
        failures: MutableList<PublishGateFailure>,
    ) {
        val migrations = input.migrations ?: CacStateMigrations()
        val accounted = schema.keys.keys + migrations.renames.keys + migrations.renames.values + migrations.drops
        for (key in savedKeys) {
            if (key !in accounted) {
                failures += PublishGateFailure(PublishGateFailureReason.UNMIGRATED_STATE_KEY, key = key)
            }
        }
    }

    private fun validateStateText(
        stateJson: String,
        schema: CacStateSchema,
        failures: MutableList<PublishGateFailure>,
    ) {
        val state = runCatching { json.parseToJsonElement(stateJson) as? JsonObject }.getOrNull()
        if (state == null) {
            failures += PublishGateFailure(PublishGateFailureReason.STATE_NOT_OBJECT)
            return
        }
        for ((key, value) in state) {
            val spec = schema.keys[key]
            if (spec == null) {
                failures += PublishGateFailure(PublishGateFailureReason.UNKNOWN_STATE_KEY, key = key)
            } else if (!typeMatches(spec.type, value)) {
                failures += PublishGateFailure(PublishGateFailureReason.STATE_TYPE_MISMATCH, key = key)
            }
        }
    }

    private fun result(
        failures: List<PublishGateFailure>,
        plan: LivingPublishPlan,
    ): LivingPublishPrecheck =
        if (failures.isEmpty()) LivingPublishPrecheck.Passed(plan) else LivingPublishPrecheck.Failed(failures.toList())
}

internal fun schemaDigest(blockJson: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(blockJson.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}
