package com.browntowndev.enclave.domain.model.cac

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CacSavedStateMigratorTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun applyMigrations_appliesDropsRenamesDefaultsInOrder() {
        val outcome =
            CacSavedStateMigrator.applyMigrations(
                """{"a":1,"b":2,"c":3}""",
                CacStateMigrations(
                    drops = listOf("c"),
                    renames = mapOf("a" to "b"),
                    defaults = mapOf("b" to "99", "d" to "4"),
                ),
            ) as CacMigrationOutcome.Applied

        assertEquals("""{"b":1,"d":4}""", parsed(outcome.stateJson).toString())
    }

    @Test
    fun applyMigrations_renameOntoExistingKeyOverwrites() {
        val outcome =
            CacSavedStateMigrator.applyMigrations(
                """{"old":"kept","target":"lost"}""",
                CacStateMigrations(renames = mapOf("old" to "target")),
            ) as CacMigrationOutcome.Applied

        assertEquals("""{"target":"kept"}""", parsed(outcome.stateJson).toString())
    }

    @Test
    fun applyMigrations_missingDropAndRenameSourceAreNoOps() {
        val outcome =
            CacSavedStateMigrator.applyMigrations(
                """{"a":1}""",
                CacStateMigrations(drops = listOf("ghost"), renames = mapOf("nope" to "b")),
            ) as CacMigrationOutcome.Applied

        assertEquals("""{"a":1}""", parsed(outcome.stateJson).toString())
    }

    @Test
    fun applyMigrations_defaultDoesNotOverrideRenamedValue() {
        val outcome =
            CacSavedStateMigrator.applyMigrations(
                """{"old":7}""",
                CacStateMigrations(renames = mapOf("old" to "new"), defaults = mapOf("new" to "0")),
            ) as CacMigrationOutcome.Applied

        assertEquals("""{"new":7}""", parsed(outcome.stateJson).toString())
    }

    @Test
    fun applyMigrations_nonObjectStateFails() {
        val outcome = CacSavedStateMigrator.applyMigrations("[1,2]", CacStateMigrations())
        assertEquals(CacSavedStateFailure.NOT_AN_OBJECT, (outcome as CacMigrationOutcome.Failed).reason)
    }

    @Test
    fun applyMigrations_malformedStateFails() {
        val outcome = CacSavedStateMigrator.applyMigrations("{oops", CacStateMigrations())
        assertEquals(CacSavedStateFailure.MALFORMED_JSON, (outcome as CacMigrationOutcome.Failed).reason)
    }

    @Test
    fun fillSchemaDefaults_fillsOnlyAbsentKeys() {
        val schema =
            CacStateSchema(
                version = 1,
                keys =
                    mapOf(
                        "present" to CacStateKeySchema(CacStateKeyType.NUMBER, hasDefault = false),
                        "level" to
                            CacStateKeySchema(
                                CacStateKeyType.NUMBER,
                                defaultValue = json.parseToJsonElement("1"),
                                hasDefault = true,
                            ),
                    ),
            )

        val filled = CacSavedStateMigrator.fillSchemaDefaults("""{"present":5}""", schema)

        assertEquals("""{"present":5,"level":1}""", parsed(filled).toString())
    }

    @Test
    fun applyMigrations_malformedDefaultFails() {
        val outcome =
            CacSavedStateMigrator.applyMigrations(
                """{"a":1}""",
                CacStateMigrations(defaults = mapOf("b" to "{oops")),
            )
        assertEquals(CacSavedStateFailure.MALFORMED_JSON, (outcome as CacMigrationOutcome.Failed).reason)
    }

    private fun parsed(stateJson: String) = json.parseToJsonElement(stateJson).jsonObject
}
