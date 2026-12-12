package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.inference.AgentLoopToolSemanticsConfig
import com.browntowndev.enclave.domain.model.inference.ToolDefaultValue
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSpecialValueRepair
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Boundary mappers from domain [ToolDefinition] metadata to the Rust
 * `agent_core` typed FFI records (ENC-701). These are the only place tool
 * semantics/catalog wire shapes are built; generation validates fail-fast
 * and every error names the tool and field at fault.
 */
object ToolCatalogFfiMapper {
    /** Full generation scope when the caller passes no names. */
    val fullScope: List<ToolDefinition>
        get() = ToolDefinition.ALL_GENERATED_TOOLS

    fun resolveDefinition(name: String): ToolDefinition =
        ToolDefinition.fromNameInGenerationScope(name)
            ?: throw IllegalArgumentException(
                "Unknown tool '$name' in catalog generation: not in ALL_TOOLS, " +
                    "ProfileAnalysisTools, or the generate_artifact pseudo-tool",
            )

    /**
     * Resolve [toolNames] to definitions, preserving order and de-duplicating.
     * An empty input means the full generation scope. When any tool is in
     * scope, the discovery helper is included (mirrors the former bundled
     * catalog precedence helper rule).
     */
    fun resolveScope(toolNames: Collection<String>): List<ToolDefinition> {
        if (toolNames.isEmpty()) return fullScope
        val resolved = LinkedHashMap<String, ToolDefinition>()
        toolNames.forEach { name -> resolved.putIfAbsent(name, resolveDefinition(name)) }
        if (resolved.isNotEmpty() && ToolDefinition.SEARCH_TOOLS.name !in resolved) {
            resolved[ToolDefinition.SEARCH_TOOLS.name] = ToolDefinition.SEARCH_TOOLS
        }
        return resolved.values.toList()
    }

    fun specsFor(toolNames: Collection<String>): List<FfiToolSpec> {
        if (toolNames.isEmpty()) return fullSpecs
        val specs = resolveScope(toolNames).map { specFor(it) }
        validateAliasCollisions(specs)
        return specs
    }

    /**
     * Exact session scope: an empty [toolNames] means no catalog tools (the
     * pre-generation `jsonForCatalog(empty) == "[]"` contract). Session
     * creation uses this; policy ports use [specsFor] where empty means the
     * full generated catalog.
     */
    fun specsForExact(toolNames: Collection<String>): List<FfiToolSpec> {
        if (toolNames.isEmpty()) return emptyList()
        val specs = resolveScope(toolNames).map { specFor(it) }
        validateAliasCollisions(specs)
        return specs
    }

    private val fullSpecs: List<FfiToolSpec> by lazy {
        val specs = fullScope.map { specFor(it) }
        validateAliasCollisions(specs)
        specs
    }

    fun specFor(definition: ToolDefinition): FfiToolSpec {
        val schema = definition.schema
        val properties = schema.properties.keys
        definition.schemaDefaults.keys.forEach { key ->
            require(key in properties) {
                "Tool '${definition.name}' schemaDefaults field '$key' is not a schema property " +
                    "(properties: ${properties.joinToString()})"
            }
        }
        schema.required.forEach { fieldName ->
            require(fieldName in properties) {
                "Tool '${definition.name}' schema required field '$fieldName' is not a schema " +
                    "property (properties: ${properties.joinToString()})"
            }
        }
        val requiredFields =
            schema.required.map { fieldName ->
                val prop = schema.properties[fieldName] as? JsonObject
                FfiFieldHint(
                    name = fieldName,
                    ty = prop?.schemaType() ?: "string",
                    description = prop?.get("description")?.jsonPrimitive?.contentOrNull ?: fieldName,
                )
            }
        val defaults =
            definition.schemaDefaults.entries.map { (key, value) ->
                FfiDefaultValue(key = key, valueJson = encodeDefaultValue(value))
            }
        val hint =
            if (requiredFields.isEmpty() && defaults.isEmpty()) {
                null
            } else {
                FfiToolSchemaHint(requiredFields = requiredFields, defaults = defaults)
            }
        return FfiToolSpec(
            name = definition.name,
            aliases = definition.catalogAliases,
            reproducible = definition.reproducible,
            schemaHint = hint,
        )
    }

    private fun validateAliasCollisions(specs: List<FfiToolSpec>) {
        fun normalize(name: String): String = name.lowercase().replace('-', '_').replace(' ', '_')
        val owners = HashMap<String, String>()
        specs.forEach { spec -> owners.putIfAbsent(normalize(spec.name), spec.name) }
        specs.forEach { spec ->
            spec.aliases.forEach { alias ->
                require(normalize(alias) != normalize(spec.name)) {
                    "Tool '${spec.name}' catalog alias '$alias' collides with its own tool name"
                }
                val existing = owners.putIfAbsent(normalize(alias), spec.name)
                require(existing == null || existing == spec.name) {
                    "Catalog alias '$alias' for tool '${spec.name}' collides with tool '$existing'"
                }
            }
        }
    }
}

object ToolSemanticsFfiMapper {
    fun semanticsFor(
        toolNames: Collection<String>,
        config: AgentLoopToolSemanticsConfig = AgentLoopToolSemanticsConfig.enclaveDefault(),
    ): FfiToolSemantics =
        if (toolNames.isEmpty() && config == AgentLoopToolSemanticsConfig.enclaveDefault()) {
            fullSemantics
        } else {
            semanticsForDefinitions(ToolCatalogFfiMapper.resolveScope(toolNames), config)
        }

    /** Exact session scope (see [ToolCatalogFfiMapper.specsForExact]). */
    fun semanticsForExact(
        toolNames: Collection<String>,
        config: AgentLoopToolSemanticsConfig = AgentLoopToolSemanticsConfig.enclaveDefault(),
    ): FfiToolSemantics =
        if (toolNames.isEmpty()) {
            semanticsForDefinitions(emptyList(), config)
        } else {
            semanticsForDefinitions(ToolCatalogFfiMapper.resolveScope(toolNames), config)
        }

    private val fullSemantics: FfiToolSemantics by lazy {
        semanticsForDefinitions(ToolCatalogFfiMapper.fullScope)
    }

    fun semanticsForDefinitions(
        definitions: List<ToolDefinition>,
        config: AgentLoopToolSemanticsConfig = AgentLoopToolSemanticsConfig.enclaveDefault(),
    ): FfiToolSemantics {
        validateConfigReferences(config)
        val byName = definitions.associateBy { it.name }
        return FfiToolSemantics(
            discovery =
                config.discovery?.takeIf { it.toolName in byName }?.let { discoveryFor(it, byName) },
            artifact =
                config.artifact
                    ?.takeIf { it.startToolName in byName && it.appendToolName in byName }
                    ?.let { artifactFor(it, byName) },
            argumentRepairs = definitions.mapNotNull { repairRuleFor(it) },
            canonicalShapes = definitions.map { canonicalShapeFor(it) },
            resultPolicies =
                definitions.mapNotNull { def ->
                    def.resultPolicy?.let { policy ->
                        FfiToolResultPolicy(
                            toolName = def.name,
                            spillStoredCopyOnly = policy.spillStoredCopyOnly,
                            skipResultTruncation = policy.skipResultTruncation,
                            preserveInMicroCompaction = policy.preserveInMicroCompaction,
                        )
                    }
                },
            compaction =
                FfiToolCompactionSemantics(
                    artifactSquash =
                        config.compaction?.artifactSquash?.takeIf { it.appendToolName in byName }?.let { squash ->
                            val appendDef = byName.getValue(squash.appendToolName)
                            requireSchemaField(appendDef, squash.idField, "compaction.artifact_squash.id_field")
                            requireSchemaField(appendDef, squash.blocksField, "compaction.artifact_squash.blocks_field")
                            FfiArtifactSquashSemantics(
                                appendToolName = squash.appendToolName,
                                idField = squash.idField,
                                blocksField = squash.blocksField,
                                totalBlocksResultField = squash.totalBlocksResultField,
                                statusField = squash.statusField,
                                successStatusValue = squash.successStatusValue,
                                summaryTemplate = squash.summaryTemplate,
                                continuationInstruction = squash.continuationInstruction,
                                snippetMaxChars = squash.snippetMaxChars.toULong(),
                            )
                        },
                ),
            greedyExtensionTools =
                config.greedyExtensionTools.filter { it.toolName in byName }.map { greedy ->
                    FfiToolGreedyExtensionSemantics(toolName = greedy.toolName, extraTurns = greedy.extraTurns)
                },
        )
    }

    private fun validateConfigReferences(config: AgentLoopToolSemanticsConfig) {
        fun resolve(section: String, toolName: String) {
            ToolDefinition.fromNameInGenerationScope(toolName)
                ?: throw IllegalArgumentException(
                    "Tool semantics config section '$section' references unknown tool '$toolName'",
                )
        }
        config.discovery?.let { discovery ->
            resolve("discovery.tool_name", discovery.toolName)
            discovery.gateExemptions.forEach { resolve("discovery.gate_exemptions.tool_name", it.toolName) }
        }
        config.artifact?.let { artifact ->
            resolve("artifact.start_tool_name", artifact.startToolName)
            resolve("artifact.append_tool_name", artifact.appendToolName)
        }
        config.compaction?.artifactSquash?.let { resolve("compaction.artifact_squash.append_tool_name", it.appendToolName) }
        config.greedyExtensionTools.forEach { resolve("greedy_extension_tools.tool_name", it.toolName) }
    }

    private fun discoveryFor(
        discovery: com.browntowndev.enclave.domain.model.inference.AgentLoopToolDiscoverySemantics,
        byName: Map<String, ToolDefinition>,
    ): FfiToolDiscoverySemantics {
        val def = byName.getValue(discovery.toolName)
        requireSchemaField(def, discovery.requestFieldName, "discovery.request_field_name")
        return FfiToolDiscoverySemantics(
            toolName = discovery.toolName,
            requestFieldName = discovery.requestFieldName,
            gateExemptions =
                discovery.gateExemptions.filter { it.toolName in byName }.map { exemption ->
                    require(exemption.reason.isNotBlank()) {
                        "Tool '${exemption.toolName}' discovery gate exemption reason must not be blank"
                    }
                    FfiDiscoveryGateExemption(
                        toolName = exemption.toolName,
                        activates = exemption.activates,
                        reason = exemption.reason,
                    )
                },
        )
    }

    private fun artifactFor(
        artifact: com.browntowndev.enclave.domain.model.inference.AgentLoopArtifactToolSemantics,
        byName: Map<String, ToolDefinition>,
    ): FfiArtifactToolSemantics {
        val appendDef = byName.getValue(artifact.appendToolName)
        requireSchemaField(appendDef, artifact.idField, "artifact.id_field")
        requireSchemaField(appendDef, artifact.appendBlocksField, "artifact.append_blocks_field")
        requireSchemaField(appendDef, artifact.completionField, "artifact.completion_field")
        return FfiArtifactToolSemantics(
            startToolName = artifact.startToolName,
            appendToolName = artifact.appendToolName,
            idField = artifact.idField,
            appendBlocksField = artifact.appendBlocksField,
            completionField = artifact.completionField,
            statusField = artifact.statusField,
            successStatusValue = artifact.successStatusValue,
            syntheticCallIdPrefix = artifact.syntheticCallIdPrefix,
            emptyAppendPayloadValueJson = encodeDefaultValue(artifact.emptyAppendPayload),
        )
    }

    private fun repairRuleFor(definition: ToolDefinition): FfiToolArgumentRepairRule? {
        val repairs = definition.argumentRepairs
        if (repairs.isEmpty) return null
        val properties = definition.schema.properties.keys
        val seenAliases = HashSet<String>()
        repairs.aliases.forEach { alias ->
            require(alias.canonical in properties) {
                "Tool '${definition.name}' argumentRepairs alias '${alias.alias}' canonical " +
                    "'${alias.canonical}' is not a schema property (properties: ${properties.joinToString()})"
            }
            require(alias.alias !in properties) {
                "Tool '${definition.name}' argumentRepairs alias '${alias.alias}' collides with a real " +
                    "schema property (properties: ${properties.joinToString()})"
            }
            require(seenAliases.add(alias.alias)) {
                "Tool '${definition.name}' argumentRepairs alias '${alias.alias}' is duplicated"
            }
        }
        val specials =
            repairs.specialValues.map { special ->
                when (special) {
                    is ToolSpecialValueRepair.ScalarToArray -> {
                        requireSchemaField(definition, special.source, "argumentRepairs.scalar_to_array.source")
                        requireSchemaField(definition, special.target, "argumentRepairs.scalar_to_array.target")
                        FfiSpecialValueRepair.ScalarToArray(source = special.source, target = special.target)
                    }
                    is ToolSpecialValueRepair.StripLeadingBracketFromArrayStrings -> {
                        requireSchemaField(definition, special.field, "argumentRepairs.strip_leading_bracket_from_array_strings.field")
                        FfiSpecialValueRepair.StripLeadingBracketFromArrayStrings(field = special.field)
                    }
                    is ToolSpecialValueRepair.ValidateStringifiedJsonArray -> {
                        requireSchemaField(definition, special.field, "argumentRepairs.validate_stringified_json_array.field")
                        FfiSpecialValueRepair.ValidateStringifiedJsonArray(field = special.field)
                    }
                }
            }
        return FfiToolArgumentRepairRule(
            toolName = definition.name,
            aliases = repairs.aliases.map { FfiParameterAlias(alias = it.alias, canonical = it.canonical) },
            specialValues = specials,
        )
    }

    /**
     * Canonical shape = generated schema property order, excluding fields
     * consumed as `scalar_to_array` repair sources (they never appear in
     * canonical post-repair arguments; e.g. `search_chat_history.query`).
     */
    private fun canonicalShapeFor(definition: ToolDefinition): FfiToolCanonicalShape {
        val repairSources =
            definition.argumentRepairs.specialValues
                .filterIsInstance<ToolSpecialValueRepair.ScalarToArray>()
                .map { it.source }
                .toSet()
        return FfiToolCanonicalShape(
            toolName = definition.name,
            orderedFields = definition.schema.properties.keys.filterNot { it in repairSources },
        )
    }

    private fun requireSchemaField(
        definition: ToolDefinition,
        field: String,
        section: String,
    ) {
        val properties = definition.schema.properties.keys
        require(field in properties) {
            "Tool '${definition.name}' $section field '$field' is not a schema property " +
                "(properties: ${properties.joinToString()})"
        }
    }
}

internal fun encodeDefaultValue(value: ToolDefaultValue): String =
    when (value) {
        is ToolDefaultValue.Text -> JsonPrimitive(value.value).toString()
        is ToolDefaultValue.Flag -> JsonPrimitive(value.value).toString()
        ToolDefaultValue.EmptyList -> "[]"
    }

private fun JsonObject.schemaType(): String {
    val typeElement = this["type"]
    return when (typeElement) {
        is JsonPrimitive -> typeElement.contentOrNull ?: "string"
        is JsonArray ->
            typeElement.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .firstOrNull { it != "null" } ?: "string"
        else ->
            (this["oneOf"] as? JsonArray)?.firstSchemaType()
                ?: (this["anyOf"] as? JsonArray)?.firstSchemaType()
                ?: "string"
    }
}

private fun JsonArray.firstSchemaType(): String? =
    firstNotNullOfOrNull { candidate ->
        when (candidate) {
            is JsonObject -> candidate.schemaType()
            is JsonPrimitive -> candidate.contentOrNull?.takeIf { it != "null" }
            else -> null
        }
    }
