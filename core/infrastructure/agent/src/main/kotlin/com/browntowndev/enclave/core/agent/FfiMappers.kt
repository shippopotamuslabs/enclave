package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.AgentManualCompactResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentArtifactStateAnchor
import com.browntowndev.enclave.domain.model.inference.AgentContextReference
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopAgentConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopArtifactToolSemantics
import com.browntowndev.enclave.domain.model.inference.AgentLoopCompactionTrigger
import com.browntowndev.enclave.domain.model.inference.AgentLoopContextPolicyTier
import com.browntowndev.enclave.domain.model.inference.AgentLoopLongLoopPolicy
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionCapabilities
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionContext
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionIoParams
import com.browntowndev.enclave.domain.model.inference.AgentLoopStateLedger
import com.browntowndev.enclave.domain.model.inference.AgentLoopToolCallFormat
import com.browntowndev.enclave.domain.model.inference.AgentLoopToolDiscoverySemantics
import com.browntowndev.enclave.domain.model.inference.AgentLoopToolSemanticsConfig
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.AgentSummaryResult
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.ToolDefaultValue
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSpecialValueRepair
import com.browntowndev.enclave.domain.model.inference.resolveSchemaPropertyType
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Canonical domain to `agent_core` FFI boundary.
 *
 * Tool catalog and semantics generation, session config, IO, session context,
 * state ledger, messages, and tool-call format map here. Generation validates
 * fail-fast and every error names the tool and field at fault. Parse-result
 * mapping stays on [RustToolEnvelopeParser]; engine events stay on [AgentEventMapper].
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
                    ty = prop?.resolveSchemaPropertyType() ?: "string",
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
        discovery: AgentLoopToolDiscoverySemantics,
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
        artifact: AgentLoopArtifactToolSemantics,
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

private fun Role.toFfi(): FfiAgentRole =
    when (this) {
        Role.USER -> FfiAgentRole.USER
        Role.ASSISTANT -> FfiAgentRole.ASSISTANT
        Role.SYSTEM -> FfiAgentRole.SYSTEM
    }

internal fun FfiAgentRole.toDomainRole(): Role =
    when (this) {
        FfiAgentRole.USER -> Role.USER
        FfiAgentRole.ASSISTANT -> Role.ASSISTANT
        FfiAgentRole.SYSTEM -> Role.SYSTEM
        FfiAgentRole.TOOL -> Role.ASSISTANT
        FfiAgentRole.COMPACT_SUMMARY -> Role.USER
    }

internal fun AgentLoopMessage.toFfi(): FfiAgentMessage =
    FfiAgentMessage(
        id = id,
        role = role.toFfi(),
        content = content,
        metadataJson = metadataJson,
    )

internal fun FfiAgentMessage.toDomain(): AgentLoopMessage =
    AgentLoopMessage(
        id = id,
        role = role.toDomainRole(),
        content = content,
        metadataJson = metadataJson,
    )

internal fun FfiContextReference.toDomain(): AgentContextReference =
    AgentContextReference(
        id = id,
        kind = kind.name,
        title = title,
        byteLen = byteLen,
        tokenEstimate = tokenEstimate,
        preview = preview,
        retrievalHint = retrievalHint,
    )

internal fun FfiManualCompactResult.toDomain(events: List<AgentLoopEvent> = emptyList()): AgentManualCompactResult =
    AgentManualCompactResult(
        summaryRef = summaryRef,
        historyRef = historyRef,
        tokensBefore = tokensBefore.toInt(),
        tokensAfter = tokensAfter.toInt(),
        events = events,
    )

internal fun AgentLoopAgentConfig.toFfi(
    toolSemantics: FfiToolSemantics?,
    toolSpecs: List<FfiToolSpec>,
): FfiAgentConfig =
    FfiAgentConfig(
        maxTurns = maxTurns,
        thresholdRatio = thresholdRatio,
        microKeepRecent = microKeepRecent,
        toolRetryLimit = toolRetryLimit,
        modelApiRetryLimit = modelApiRetryLimit,
        modelApiRetryBaseDelayMs = modelApiRetryBaseDelayMs,
        toolSemantics = toolSemantics,
        toolSpecs = toolSpecs,
        toolCallFormat = toolCallFormat.toFfi(),
        toolResultBudgetCloudBytes = toolResultBudgetCloudBytes,
        toolResultBudgetRelaxedBytes = toolResultBudgetRelaxedBytes,
        toolResultTruncationPressureRatio = toolResultTruncationPressureRatio,
        midTurnThresholdRatio = midTurnThresholdRatio,
        postToolResultThresholdRatio = postToolResultThresholdRatio,
        manualCompactThresholdRatio = manualCompactThresholdRatio,
        allowFifoOnPreflight = allowFifoOnPreflight,
        allowFifoOnMidTurn = allowFifoOnMidTurn,
        allowFifoOnPostToolResult = allowFifoOnPostToolResult,
        requireSnapshotBeforeFifo = requireSnapshotBeforeFifo,
        enableContextStore = enableContextStore,
        enableStateLedger = enableStateLedger,
        enableToolSchemaDeferral = enableToolSchemaDeferral,
        enableFileCondensation = enableFileCondensation,
        enableManualCompact = enableManualCompact,
        toolSpillThresholdBytes = toolSpillThresholdBytes,
        terminalSpillThresholdBytes = terminalSpillThresholdBytes,
        historySnapshotThresholdTokens = historySnapshotThresholdTokens,
        fileOutlineThresholdTokens = fileOutlineThresholdTokens,
        promptCacheAnchorThresholdTokens = promptCacheAnchorThresholdTokens,
        outputReserveRatio = outputReserveRatio,
        outputReserveFloorTokens = outputReserveFloorTokens,
        outputReserveMaxTokens = outputReserveMaxTokens,
        preflightTokenThreshold = preflightTokenThreshold,
        midTurnTokenThreshold = midTurnTokenThreshold,
        postToolResultTokenThreshold = postToolResultTokenThreshold,
        messageThreshold = messageThreshold,
        retentionWindowTokens = retentionWindowTokens,
        maxModelRequestsPerTurn = maxModelRequestsPerTurn,
        enableLoopHooks = enableLoopHooks,
        enablePendingWorkGuard = enablePendingWorkGuard,
        longLoop = longLoop.toFfi(),
    )

private fun AgentLoopLongLoopPolicy.toFfi(): FfiLongLoopPolicy =
    FfiLongLoopPolicy(
        maxToolTurns = maxToolTurns,
        sidecarByteBudgetPerCall = sidecarByteBudgetPerCall,
        sidecarTotalByteBudget = sidecarTotalByteBudget,
        summarizeAfterToolTurns = summarizeAfterToolTurns,
        compactEveryNToolTurns = compactEveryNToolTurns,
    )

internal fun AgentLoopSessionCapabilities.toFfi(): FfiSessionCapabilities =
    FfiSessionCapabilities(
        summarizationAllowed = summarizationAllowed,
        kvFixed = kvFixed,
        toolResultBudgetTokens = toolResultBudgetTokens,
        contextPolicyTier = contextPolicyTier.toFfi(),
        toolSchemaDeferralSupported = toolSchemaDeferralSupported,
        fileBackedContextSupported = fileBackedContextSupported,
        promptCacheSupported = promptCacheSupported,
        historyRewriteSupported = historyRewriteSupported,
        lifecycleHooksSupported = lifecycleHooksSupported,
    )

private fun AgentLoopContextPolicyTier.toFfi(): FfiContextPolicyTier =
    when (this) {
        AgentLoopContextPolicyTier.HOSTED_MUTABLE -> FfiContextPolicyTier.HOSTED_MUTABLE
        AgentLoopContextPolicyTier.HOSTED_PROXY -> FfiContextPolicyTier.HOSTED_PROXY
        AgentLoopContextPolicyTier.LOCAL_MUTABLE -> FfiContextPolicyTier.LOCAL_MUTABLE
        AgentLoopContextPolicyTier.FIXED_KV -> FfiContextPolicyTier.FIXED_KV
        AgentLoopContextPolicyTier.HIGH_CONTEXT -> FfiContextPolicyTier.HIGH_CONTEXT
        AgentLoopContextPolicyTier.SMALL_CONTEXT -> FfiContextPolicyTier.SMALL_CONTEXT
    }

internal fun FfiCompactionTrigger.toDomain(): AgentLoopCompactionTrigger =
    when (this) {
        FfiCompactionTrigger.PREFLIGHT -> AgentLoopCompactionTrigger.PREFLIGHT
        FfiCompactionTrigger.MID_TURN -> AgentLoopCompactionTrigger.MID_TURN
        FfiCompactionTrigger.POST_TOOL_RESULT -> AgentLoopCompactionTrigger.POST_TOOL_RESULT
        FfiCompactionTrigger.MANUAL -> AgentLoopCompactionTrigger.MANUAL
    }

internal fun AgentLoopSessionIoParams.toFfi(): FfiSessionIoParams =
    FfiSessionIoParams(
        provider = provider,
        contextWindowTokens = contextWindowTokens,
        toolSchemas =
            toolSchemas.map { entry ->
                FfiToolSchemaEntry(
                    name = entry.name,
                    description = entry.description,
                    reproducible = entry.reproducible,
                    deferrable = entry.deferrable,
                    maxResultBytes = entry.maxResultBytes,
                )
            },
        systemPrompt = systemPrompt,
    )

internal fun AgentLoopSessionContext.toFfi(): FfiSessionContext =
    FfiSessionContext(
        chatId = chatId,
        userMessageId = userMessageId,
        assistantMessageId = assistantMessageId,
        historySnapshotIds = historySnapshotIds,
        pendingWork = pendingWork,
        forceFinishBlocked = forceFinishBlocked,
        includedFiles =
            includedFiles.map { file ->
                FfiIncludedFile(path = file.path, tokenEstimate = file.tokenEstimate, content = file.content)
            },
    )

internal fun FfiStateLedger.toDomain(): AgentLoopStateLedger =
    AgentLoopStateLedger(
        objective = objective,
        constraints = constraints,
        decisions = decisions,
        openQuestions = openQuestions,
        touchedFiles = touchedFiles,
        toolDecisions = toolDecisions,
        artifactStates =
            artifactStates.map { anchor ->
                AgentArtifactStateAnchor(
                    artifactId = anchor.artifactId,
                    observedTotalBlocks = anchor.observedTotalBlocks,
                    lastBlockPreview = anchor.lastBlockPreview,
                    continuationInstruction = anchor.continuationInstruction,
                )
            },
        summaryRefs = summaryRefs,
        historyRefs = historyRefs,
        retired = retired,
        retirementArtifacts = retirementArtifacts,
    )

internal fun AgentModelTurnResult.toFfi(loggingPort: LoggingPort? = null): FfiModelResponse =
    FfiModelResponse(
        assistantText = FfiPayloadGuard.capAssistantText(assistantText, loggingPort),
        toolCalls = toolCalls.map { it.toFfi(loggingPort) },
        finishReason = finishReason.toFfi(),
        providerReasoningContent = providerReasoningContent,
    )

private fun AgentRawToolCall.toFfi(loggingPort: LoggingPort? = null): FfiRawToolCall =
    FfiRawToolCall(
        id = id,
        name = name,
        argumentsJson = FfiPayloadGuard.capToolArgs(argumentsJson, name, loggingPort),
    )

private fun AgentFinishReason.toFfi(): FfiFinishReason =
    when (this) {
        AgentFinishReason.ToolUse -> FfiFinishReason.ToolUse
        AgentFinishReason.Stop -> FfiFinishReason.Stop
        AgentFinishReason.MaxTokens -> FfiFinishReason.MaxTokens
        is AgentFinishReason.Other -> FfiFinishReason.Other(reason)
    }

internal fun AgentToolResult.toFfi(): FfiToolResultRecord =
    FfiToolResultRecord(
        callId = callId,
        resultJson = resultJson,
        truncated = truncated,
        softFailure = softFailure,
        activatedToolNames = activatedToolNames,
    )

internal fun AgentSummaryResult.toFfi(): FfiSummaryResult =
    FfiSummaryResult(
        summaryText = summaryText,
        lastMessageId = lastMessageId,
    )

internal fun AgentLoopToolCallFormat.toFfi(): FfiToolCallFormat =
    when (this) {
        AgentLoopToolCallFormat.STRUCTURED -> FfiToolCallFormat.STRUCTURED
        AgentLoopToolCallFormat.DSML -> FfiToolCallFormat.DSML
        AgentLoopToolCallFormat.CDATA -> FfiToolCallFormat.CDATA
        AgentLoopToolCallFormat.BRACKET_ARRAY -> FfiToolCallFormat.BRACKET_ARRAY
        AgentLoopToolCallFormat.XML_TOOL_CALL -> FfiToolCallFormat.XML_TOOL_CALL
        AgentLoopToolCallFormat.RAW_JSON -> FfiToolCallFormat.RAW_JSON
        AgentLoopToolCallFormat.CALL_BRACE -> FfiToolCallFormat.CALL_BRACE
    }
