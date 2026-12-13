package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.inference.AgentLoopToolSemanticsConfig
import com.browntowndev.enclave.domain.model.inference.SearchToolsParams
import com.browntowndev.enclave.domain.model.inference.ToolArgumentRepairs
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolParameterAlias
import com.browntowndev.enclave.domain.model.inference.ToolSchema
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/**
 * Golden equivalence (ENC-701): generated typed FFI semantics/catalog output
 * is compared parse-by-parse against the captured pre-391 JSON payloads in
 * `enc701-goldens/` (37 tools now generated vs 20 bundled + 11 coding on
 * fallbacks).
 */
class ToolFfiMappersTest {
    private val semanticsGolden =
        Json.parseToJsonElement(loadGolden("agent_loop_enclave_tool_semantics.golden.json")).jsonObject
    private val catalogGolden =
        Json.parseToJsonElement(loadGolden("agent_loop_tool_catalog.golden.json")).jsonObject

    private fun loadGolden(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("enc701-goldens/$name")) {
            "missing golden fixture $name"
        }.bufferedReader().use { it.readText() }

    @Test
    fun generatedSemantics_matchGoldenRepairsShapesPoliciesAndGlobals() {
        val generated = ToolSemanticsFfiMapper.semanticsFor(emptyList())

        // argument_repairs: exact per-tool equivalence with the golden entries.
        val goldenRepairs =
            semanticsGolden.getValue("argument_repairs").jsonArray.associate { entry ->
                val obj = entry.jsonObject
                obj.getValue("tool_name").jsonPrimitive.content to obj
            }
        val generatedRepairs = generated.argumentRepairs.associateBy { it.toolName }
        assertEquals(goldenRepairs.keys, generatedRepairs.keys)
        goldenRepairs.forEach { (toolName, golden) ->
            val rule = generatedRepairs.getValue(toolName)
            val goldenAliases =
                golden.getValue("aliases").jsonArray.map { alias ->
                    val aliasObj = alias.jsonObject
                    aliasObj.getValue("alias").jsonPrimitive.content to
                        aliasObj.getValue("canonical").jsonPrimitive.content
                }
            assertEquals(
                goldenAliases.toSet(),
                rule.aliases.map { it.alias to it.canonical }.toSet(),
                "$toolName aliases",
            )
            val goldenSpecials =
                golden.getValue("special_values").jsonArray.map { entry ->
                    val obj = entry.jsonObject
                    when (obj.getValue("type").jsonPrimitive.content) {
                        "scalar_to_array" ->
                            "scalar_to_array:" + obj.getValue("source").jsonPrimitive.content +
                                ">" + obj.getValue("target").jsonPrimitive.content
                        "strip_leading_bracket_from_array_strings" ->
                            "strip_leading_bracket_from_array_strings:" +
                                obj.getValue("field").jsonPrimitive.content
                        else ->
                            "validate_stringified_json_array:" + obj.getValue("field").jsonPrimitive.content
                    }
                }
            val generatedSpecials =
                rule.specialValues.map { special ->
                    when (special) {
                        is FfiSpecialValueRepair.ScalarToArray ->
                            "scalar_to_array:${special.source}>${special.target}"
                        is FfiSpecialValueRepair.StripLeadingBracketFromArrayStrings ->
                            "strip_leading_bracket_from_array_strings:${special.field}"
                        is FfiSpecialValueRepair.ValidateStringifiedJsonArray ->
                            "validate_stringified_json_array:${special.field}"
                    }
                }
            assertEquals(goldenSpecials, generatedSpecials, "$toolName special_values")
        }

        // canonical_shapes: every golden shape equals the derived shape, and
        // full-scope generation covers exactly the generation registries.
        val generatedShapes = generated.canonicalShapes.associateBy { it.toolName }
        assertEquals(
            ToolDefinition.ALL_GENERATED_TOOLS.map { it.name }.toSet(),
            generatedShapes.keys,
        )
        semanticsGolden.getValue("canonical_shapes").jsonArray.forEach { entry ->
            val obj = entry.jsonObject
            val toolName = obj.getValue("tool_name").jsonPrimitive.content
            val goldenFields = obj.getValue("ordered_fields").jsonArray.map { it.jsonPrimitive.content }
            assertEquals(goldenFields, generatedShapes.getValue(toolName).orderedFields, "$toolName shape")
        }

        // result_policies: exact equivalence.
        val goldenPolicies =
            semanticsGolden.getValue("result_policies").jsonArray.map { entry ->
                val obj = entry.jsonObject
                obj.getValue("tool_name").jsonPrimitive.content to
                    Triple(
                        obj.getValue("spill_stored_copy_only").jsonPrimitive.content.toBoolean(),
                        obj.getValue("skip_result_truncation").jsonPrimitive.content.toBoolean(),
                        obj.getValue("preserve_in_micro_compaction").jsonPrimitive.content.toBoolean(),
                    )
            }.toMap()
        val generatedPolicies =
            generated.resultPolicies.associate { policy ->
                policy.toolName to
                    Triple(policy.spillStoredCopyOnly, policy.skipResultTruncation, policy.preserveInMicroCompaction)
            }
        assertEquals(goldenPolicies, generatedPolicies)

        // greedy extension: derived from definitions.
        assertEquals(
            listOf("append_blocks" to 20u),
            generated.greedyExtensionTools.map { it.toolName to it.extraTurns },
        )

        // discovery: golden always_callable/companion translates to gate exemptions.
        val discovery = generated.discovery!!
        assertEquals("tool_discovery_tool", discovery.toolName)
        assertEquals("capability", discovery.requestFieldName)
        assertEquals(
            setOf("tool_discovery_tool" to false, "read_context_reference" to true),
            discovery.gateExemptions.map { it.toolName to it.activates }.toSet(),
        )

        // artifact + compaction squash globals.
        val artifact = generated.artifact!!
        assertEquals("start_artifact", artifact.startToolName)
        assertEquals("append_blocks", artifact.appendToolName)
        assertEquals("artifactId", artifact.idField)
        assertEquals("blocks", artifact.appendBlocksField)
        assertEquals("isComplete", artifact.completionField)
        assertEquals("status", artifact.statusField)
        assertEquals("success", artifact.successStatusValue)
        assertEquals("auto-finalize-", artifact.syntheticCallIdPrefix)
        assertEquals("[]", artifact.emptyAppendPayloadValueJson)
        val squash = generated.compaction.artifactSquash!!
        assertEquals("append_blocks", squash.appendToolName)
        assertEquals("artifactId", squash.idField)
        assertEquals("blocks", squash.blocksField)
        assertEquals("totalBlocks", squash.totalBlocksResultField)
        assertEquals("status", squash.statusField)
        assertEquals("success", squash.successStatusValue)
        assertTrue(squash.summaryTemplate.contains("{total}"))
        assertEquals("Continue appending.", squash.continuationInstruction)
        assertEquals(200uL, squash.snippetMaxChars)
    }

    @Test
    fun generatedCatalog_matchesGoldenAliasesReproducibleAndDefaults() {
        val goldenTools =
            catalogGolden.getValue("tools").jsonArray.map { it.jsonObject }
        val goldenNames = goldenTools.map { it.getValue("name").jsonPrimitive.content }
        val generated = ToolCatalogFfiMapper.specsFor(goldenNames).associateBy { it.name }
        assertEquals(goldenNames.toSet(), generated.keys)

        goldenTools.forEach { golden ->
            val name = golden.getValue("name").jsonPrimitive.content
            val spec = generated.getValue(name)
            val goldenAliases = golden.getValue("aliases").jsonArray.map { it.jsonPrimitive.content }
            assertEquals(goldenAliases, spec.aliases, "$name aliases")
            assertEquals(
                golden.getValue("reproducible").jsonPrimitive.content.toBoolean(),
                spec.reproducible,
                "$name reproducible",
            )
            val goldenHint = golden["schema_hint"] as? kotlinx.serialization.json.JsonObject
            if (goldenHint != null) {
                val hintObj = goldenHint.jsonObject
                val generatedHint = spec.schemaHint
                assertTrue(generatedHint != null, "$name generated schema_hint must be present")
                val generatedRequired = generatedHint!!.requiredFields.associateBy { it.name }
                hintObj["required_fields"]?.jsonArray.orEmpty().forEach { field ->
                    val fieldObj = field.jsonObject
                    val fieldName = fieldObj.getValue("name").jsonPrimitive.content
                    val generatedField = generatedRequired.getValue(fieldName)
                    assertEquals(
                        fieldObj.getValue("ty").jsonPrimitive.content,
                        generatedField.ty,
                        "$name required field $fieldName type",
                    )
                    val schemaDescription =
                        ToolDefinition.fromNameInGenerationScope(name)!!.schema.properties[fieldName]
                            ?.jsonObject?.get("description")?.jsonPrimitive?.content
                    assertEquals(schemaDescription, generatedField.description, "$name required field $fieldName description")
                }
                val generatedDefaults = generatedHint.defaults.associate { it.key to it.valueJson }
                hintObj["defaults"]?.jsonObject.orEmpty().forEach { (key, value) ->
                    assertEquals(value.toString(), generatedDefaults[key], "$name default $key")
                }
            }
        }
    }

    @Test
    fun generatedCatalog_coversCodingToolsWithFullSchemaHints() {
        val specs = ToolCatalogFfiMapper.specsFor(emptyList()).associateBy { it.name }
        val codingNames =
            ToolDefinition.ALL_TOOLS.filter { it.name in CODING_NAMES }.map { it.name }
        assertEquals(11, codingNames.size)
        codingNames.forEach { name ->
            val spec = specs.getValue(name)
            assertTrue(spec.schemaHint != null || ToolDefinition.fromName(name)!!.schema.required.isEmpty(), "$name hint")
            val expectedRequired = ToolDefinition.fromName(name)!!.schema.required
            assertEquals(
                expectedRequired,
                spec.schemaHint?.requiredFields?.map { it.name }.orEmpty(),
                "$name required fields",
            )
        }
        // Pseudo-tool and profile registries are covered by full generation.
        assertTrue("generate_artifact" in specs)
        assertTrue("list_conversations" in specs)
    }

    @Test
    fun generation_failsLoudOnBadRepairCanonical() {
        val bad =
            ToolDefinition.READ_FILE.copy(
                argumentRepairs =
                    ToolArgumentRepairs(
                        aliases = listOf(ToolParameterAlias(alias = "file_path", canonical = "no_such_field")),
                    ),
            )
        val error =
            assertThrows<IllegalArgumentException> {
                ToolSemanticsFfiMapper.semanticsForDefinitions(listOf(bad))
            }
        assertTrue(error.message!!.contains("read_file"), error.message)
        assertTrue(error.message!!.contains("no_such_field"), error.message)
    }

    @Test
    fun generation_failsLoudOnAliasCollidingWithRealProperty() {
        val bad =
            ToolDefinition.READ_FILE.copy(
                argumentRepairs =
                    ToolArgumentRepairs(
                        aliases = listOf(ToolParameterAlias(alias = "path", canonical = "path")),
                    ),
            )
        val error =
            assertThrows<IllegalArgumentException> {
                ToolSemanticsFfiMapper.semanticsForDefinitions(listOf(bad))
            }
        assertTrue(error.message!!.contains("read_file"), error.message)
        assertTrue(error.message!!.contains("path"), error.message)
    }

    @Test
    fun generation_failsLoudOnUnknownCatalogNameAndDanglingConfigReference() {
        val unknown =
            assertThrows<IllegalArgumentException> {
                ToolCatalogFfiMapper.specsFor(listOf("no_such_tool_xyz"))
            }
        assertTrue(unknown.message!!.contains("no_such_tool_xyz"), unknown.message)

        val dangling =
            AgentLoopToolSemanticsConfig(
                discovery = null,
                artifact = null,
                greedyExtensionTools =
                    listOf(
                        com.browntowndev.enclave.domain.model.inference.AgentLoopToolGreedyExtensionSemantics(
                            toolName = "ghost_tool",
                            extraTurns = 3u,
                        ),
                    ),
            )
        val error =
            assertThrows<IllegalArgumentException> {
                ToolSemanticsFfiMapper.semanticsFor(listOf("web_search"), dangling)
            }
        assertTrue(error.message!!.contains("ghost_tool"), error.message)
        assertFalse(error.message!!.contains("web_search"))
    }

    @Test
    fun agnosticConfig_generatesEmptySemanticsSections() {
        val generated =
            ToolSemanticsFfiMapper.semanticsFor(
                listOf("web_search"),
                AgentLoopToolSemanticsConfig.agnostic(),
            )
        assertTrue(generated.discovery == null)
        assertTrue(generated.artifact == null)
        assertTrue(generated.greedyExtensionTools.isEmpty())
        // Per-tool repairs/policies still derive from definitions in scope.
        assertTrue(generated.canonicalShapes.any { it.toolName == "web_search" })
    }

    @Test
    fun requiredFieldType_usesSharedHelperAndDefaultsWhenTypeIsAbsent() {
        val previousProvider = ToolDefinition.schemaProvider
        ToolDefinition.schemaProvider = null
        try {
            val tool =
                ToolDefinition(
                    name = "type_probe",
                    description = "probe",
                    parametersClass = SearchToolsParams::class,
                    schemaOverride =
                        ToolSchema(
                            properties =
                                buildJsonObject {
                                    putJsonObject("author") {
                                        putJsonArray("type") {
                                            add(JsonPrimitive("null"))
                                            add(JsonPrimitive("string"))
                                        }
                                    }
                                    putJsonObject("title") {
                                        put("description", "A title")
                                    }
                                },
                            required = listOf("author", "title"),
                        ),
                )

            val hints =
                ToolCatalogFfiMapper.specFor(tool).schemaHint!!
                    .requiredFields
                    .associate { it.name to (it.ty to it.description) }

            assertEquals("string" to "author", hints["author"])
            assertEquals("string" to "A title", hints["title"])
        } finally {
            ToolDefinition.schemaProvider = previousProvider
        }
    }

    private companion object {
        val CODING_NAMES =
            setOf(
                "start_coding_session",
                "run_command",
                "read_file",
                "write_file",
                "edit_file",
                "list_processes",
                "read_process_log",
                "kill_process",
                "coding_session_status",
                "set_coding_todos",
                "stop_coding_session",
            )
    }
}
