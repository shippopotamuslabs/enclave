package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.reflect.KClass

data class ToolDefinition(
    val name: String,
    val description: String,
    val parametersClass: KClass<out ToolParameters>,
    val displayName: String? = null,
    val schemaOverride: ToolSchema? = null,
    val disclosureMode: ToolDisclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
    val supportsLazyDisclosure: Boolean = true,
    val argumentRepairs: ToolArgumentRepairs = ToolArgumentRepairs(),
    val resultPolicy: ToolResultPolicy? = null,
    val greedyExtensionTurns: UInt? = null,
    val catalogAliases: List<String> = emptyList(),
    val reproducible: Boolean = true,
    val schemaDefaults: Map<String, ToolDefaultValue> = emptyMap(),
    val categories: List<ToolCategory> = emptyList(),
    val kind: ToolKind = ToolKind.REAL,
    /**
     * Canonical names of built-in tools that must be surfaced and callable
     * whenever this tool is surfaced (ENC-1318). Enforced by
     * `ToolPrerequisiteGraphTest` (real targets, no cycles).
     */
    val prerequisites: Set<String> = emptySet(),
) {
    val schema: ToolSchema by lazy {
        schemaProvider?.getSchema(name)?.let { ToolSchema.fromFullSchema(it) }
            ?: schemaOverride
            ?: ToolSchemaGenerator.generateSchema(parametersClass)
    }

    val parametersJson: String by lazy {
        schema.toString()
    }

    fun toExample(strategy: ToolCallStrategy): String =
        when (strategy) {
            ToolCallStrategy.JSON_XML_ENVELOPE -> {
                val arguments = buildExampleJsonMap()
                "<tool_call>{\"name\":\"$name\",\"arguments\":$arguments}</tool_call>"
            }
            ToolCallStrategy.LITE_RT_NATIVE -> {
                val args = buildExampleLiteRtArgs()
                "call:$name{$args}"
            }
            ToolCallStrategy.SDK_NATIVE -> ""
        }

    fun catalogEntry(): ToolCatalogEntry {
        val (required, optional) = ToolParameters.extractArgumentHints(schema)
        return ToolCatalogEntry(
            name = name,
            description = description,
            disclosureMode = disclosureMode,
            requiredArguments = required,
            optionalArguments = optional,
            categoryTags = categories.map { it.tag },
            catalogAliases = catalogAliases,
        )
    }

    private fun buildExampleJsonMap(): String {
        val entries =
            schema.properties.map { (key, value) ->
                exampleEntry(
                    key = key,
                    value = value,
                )
            }
        return buildJsonObject {
            entries.forEach { (key, element) -> put(key, element) }
        }.toString()
    }

    /** Example entry for one schema property: its key paired with the example element. */
    private fun exampleEntry(
        key: String,
        value: JsonElement,
    ): Pair<String, JsonElement> = key to exampleElementFor(value as JsonObject)

    /** Example element for a property object: its enum value when declared, else a type placeholder. */
    private fun exampleElementFor(jsonObject: JsonObject): JsonElement {
        jsonObject.firstEnumValue()?.let { return it }
        val type = jsonObject.resolveSchemaPropertyType() ?: "string"
        return when (type) {
            "string" -> JsonPrimitive("...")
            "integer", "number" -> JsonPrimitive(0)
            "boolean" -> JsonPrimitive(false)
            "array" -> JsonArray(listOf(arrayExampleElement(jsonObject["items"]?.jsonObject)))
            else -> buildJsonObject {}
        }
    }

    /** Example element for an array's items object: enum, paragraph block, or typed placeholder. */
    private fun arrayExampleElement(itemsObj: JsonObject?): JsonElement {
        itemsObj?.firstEnumValue()?.let { return it }
        if (isObjectLikeItems(itemsObj)) {
            return buildJsonObject {
                put("type", "paragraph")
                put("text", "...")
            }
        }
        return primitiveExampleElement(itemsObj?.resolveSchemaPropertyType() ?: "string")
    }

    /** Whether array items declare a composite (object/oneOf/anyOf) shape. */
    private fun isObjectLikeItems(itemsObj: JsonObject?): Boolean =
        itemsObj?.containsKey("oneOf") == true ||
            itemsObj?.containsKey("anyOf") == true ||
            itemsObj?.resolveSchemaPropertyType() == "object"

    /** Typed placeholder element for a schema type name. */
    private fun primitiveExampleElement(type: String): JsonElement =
        when (type) {
            "integer", "number" -> JsonPrimitive(0)
            "boolean" -> JsonPrimitive(false)
            else -> JsonPrimitive("...")
        }

    private fun buildExampleLiteRtArgs(): String {
        val properties = schema.properties
        return properties.entries.joinToString(", ") { (key, value) ->
            val jsonObject = value as JsonObject
            val type = jsonObject.resolveSchemaPropertyType() ?: "string"
            val enumValue = jsonObject.firstEnumValue()

            val exampleVal =
                if (enumValue != null) {
                    "<|\"|>${enumValue.exampleLiteral()}<|\"|>"
                } else {
                    when (type) {
                        "string" -> "<|\"|>...<|\"|>"
                        "integer", "number" -> "0"
                        "boolean" -> "false"
                        "array" -> {
                            val itemsObj = jsonObject["items"]?.jsonObject
                            val inner =
                                when {
                                    itemsObj?.firstEnumValue() != null -> {
                                        requireNotNull(itemsObj?.firstEnumValue()) {
                                            "Array items enum value was checked non-null above"
                                        }.exampleLiteral()
                                    }
                                    itemsObj?.containsKey("oneOf") == true ||
                                        itemsObj?.containsKey("anyOf") == true ||
                                        itemsObj?.resolveSchemaPropertyType() == "object" -> {
                                        """[{"type":"paragraph","text":"..."}]"""
                                    }
                                    else -> "..."
                                }
                            "<|\"|>$inner<|\"|>"
                        }
                        else -> "<|\"|>...<|\"|>"
                    }
                }
            "$key: $exampleVal"
        }
    }

    companion object {
        var schemaProvider: DynamicToolSchemaProvider? = null

        val SEARCH_TOOLS = CoreToolDefinitions.SEARCH_TOOLS
        val READ_CONTEXT_REFERENCE = CoreToolDefinitions.READ_CONTEXT_REFERENCE
        val WEB_SEARCH = CoreToolDefinitions.WEB_SEARCH
        val WEB_EXTRACT = CoreToolDefinitions.WEB_EXTRACT
        val ATTACHED_IMAGE_INSPECT = CoreToolDefinitions.ATTACHED_IMAGE_INSPECT
        val SEARCH_CHAT_HISTORY = CoreToolDefinitions.SEARCH_CHAT_HISTORY
        val SEARCH_CHAT = CoreToolDefinitions.SEARCH_CHAT
        val GET_MESSAGE_CONTEXT = CoreToolDefinitions.GET_MESSAGE_CONTEXT
        val MANAGE_MEMORIES = CoreToolDefinitions.MANAGE_MEMORIES
        val START_ARTIFACT = CoreToolDefinitions.START_ARTIFACT
        val APPEND_BLOCKS = CoreToolDefinitions.APPEND_BLOCKS
        val SEARCH_CURRENT_ARTIFACT = CoreToolDefinitions.SEARCH_CURRENT_ARTIFACT
        val X_SEARCH = XMediaToolDefinitions.X_SEARCH
        val GENERATE_IMAGE = XMediaToolDefinitions.GENERATE_IMAGE
        val GENERATE_VIDEO = XMediaToolDefinitions.GENERATE_VIDEO
        val GENERATE_MUSIC = XMediaToolDefinitions.GENERATE_MUSIC
        val X_GET_THREAD = XMediaToolDefinitions.X_GET_THREAD
        val X_TRENDING = XMediaToolDefinitions.X_TRENDING
        val X_USER_TWEETS = XMediaToolDefinitions.X_USER_TWEETS
        val X_MENTION_SEARCH = XMediaToolDefinitions.X_MENTION_SEARCH
        val START_CODING_SESSION = CodingToolDefinitions.START_CODING_SESSION
        val LIST_CODING_ENVIRONMENTS = CodingToolDefinitions.LIST_CODING_ENVIRONMENTS
        val RUN_COMMAND = CodingToolDefinitions.RUN_COMMAND
        val READ_FILE = CodingToolDefinitions.READ_FILE
        val WRITE_FILE = CodingToolDefinitions.WRITE_FILE
        val EDIT_FILE = CodingToolDefinitions.EDIT_FILE
        val LIST_PROCESSES = CodingToolDefinitions.LIST_PROCESSES
        val READ_PROCESS_LOG = CodingToolDefinitions.READ_PROCESS_LOG
        val KILL_PROCESS = CodingToolDefinitions.KILL_PROCESS
        val CODING_SESSION_STATUS = CodingToolDefinitions.CODING_SESSION_STATUS
        val SET_CODING_TODOS = CodingToolDefinitions.SET_CODING_TODOS
        val STOP_CODING_SESSION = CodingToolDefinitions.STOP_CODING_SESSION
        val GENERATE_ARTIFACT = CoreToolDefinitions.GENERATE_ARTIFACT
        val SEARCH_LIBRARY = LibraryToolDefinitions.SEARCH_LIBRARY
        val LIST_LIBRARY_DOCUMENTS = LibraryToolDefinitions.LIST_LIBRARY_DOCUMENTS
        val ATTACH_LIBRARY_DOCUMENT = LibraryToolDefinitions.ATTACH_LIBRARY_DOCUMENT

        /**
         * Every [ToolDefinition] declared in this companion, in declaration order,
         * collected by plain reflection (ENC-985): Kotlin stores companion properties
         * as static fields on the outer class, so this reads the static
         * ToolDefinition-typed fields of [ToolDefinition] itself. Adding a tool val
         * here enters it into the universes below by construction; there is no
         * registration list to forget, and the tool fields are all referenced
         * directly by name across the codebase, so shrinking cannot strip them.
         * Groupings here are List/Set vals, so the only static ToolDefinition-typed
         * fields are the tools themselves. Declared after every tool val: fields
         * below it would not be initialized yet when the reflection runs.
         */
        private val DECLARED_TOOLS: List<ToolDefinition> =
            ToolDefinition::class.java.declaredFields
                .filter { field -> field.type == ToolDefinition::class.java && java.lang.reflect.Modifier.isStatic(field.modifiers) }
                .map { field -> field.apply { isAccessible = true }.get(null) as ToolDefinition }

        /**
         * The tool universe: every declared tool whose [ToolDefinition.kind] is
         * [ToolKind.REAL], in declaration order (ENC-985). Declaration order is
         * the universe order: the coding tools are declared last, in family order.
         */
        val ALL_TOOLS: List<ToolDefinition> = DECLARED_TOOLS.filter { it.kind == ToolKind.REAL }

        /** Declared pseudo-tools (today only [GENERATE_ARTIFACT]), in declaration order. */
        val PSEUDO_TOOLS: List<ToolDefinition> = DECLARED_TOOLS.filter { it.kind == ToolKind.PSEUDO }

        /** The CAC coding tools, in family order: the [ToolCategory.CODING] slice of [ALL_TOOLS] (ENC-971). */
        val CODING_TOOLS: List<ToolDefinition> = ALL_TOOLS.filter { ToolCategory.CODING in it.categories }

        /** Names of [CODING_TOOLS], in family order. */
        val CODING_TOOL_NAMES: List<String> = CODING_TOOLS.map { it.name }

        /** [CODING_TOOL_NAMES] as a set — the single source for coding-family membership checks. */
        val CODING_TOOL_NAME_SET: Set<String> = CODING_TOOL_NAMES.toSet()

        /** Names of the [ToolCategory.WEB] slice of [ALL_TOOLS] (ENC-985 category name set). */
        val WEB_TOOL_NAME_SET: Set<String> = ALL_TOOLS.toolNamesInCategory(ToolCategory.WEB)

        val X_TOOL_NAME_SET: Set<String> = ALL_TOOLS.toolNamesInCategory(ToolCategory.X)

        /**
         * Names of the [ToolCategory.X_COMPANION] slice of [ALL_TOOLS], in
         * declaration order — the hidden X companion family anchored by
         * [ToolFamily.X_COMPANION] (ENC-985). Membership is declared on the
         * tools via the category; [X_SEARCH] carries only [ToolCategory.X],
         * so it is excluded by construction, never by name.
         */
        val X_COMPANION_TOOL_NAME_SET: Set<String> = ALL_TOOLS.toolNamesInCategory(ToolCategory.X_COMPANION)

        val MEMORY_TOOL_NAME_SET: Set<String> = ALL_TOOLS.toolNamesInCategory(ToolCategory.MEMORY)

        val MEDIA_TOOL_NAME_SET: Set<String> = ALL_TOOLS.toolNamesInCategory(ToolCategory.MEDIA)

        val LIBRARY_TOOL_NAME_SET: Set<String> = ALL_TOOLS.toolNamesInCategory(ToolCategory.LIBRARY)

        val ARTIFACT_TOOL_NAME_SET: Set<String> = ALL_TOOLS.toolNamesInCategory(ToolCategory.ARTIFACT)

        /**
         * Cohesive built-in family bundles that must always attach atomically —
         * never as a partial ranked slice (ENC-1318).
         */
        val ATOMIC_FAMILY_BUNDLES: List<Set<String>> =
            listOf(
                CODING_TOOL_NAME_SET,
                ARTIFACT_TOOL_NAME_SET,
                LIBRARY_TOOL_NAME_SET,
                MEMORY_TOOL_NAME_SET,
                X_COMPANION_TOOL_NAME_SET,
                MEDIA_TOOL_NAME_SET,
            )

        /**
         * The gate-handled coding pair: start/stop are handled by the inference
         * host gate (ENC-392/395), not by the coding tool executor.
         */
        private val GATE_HANDLED_CODING_TOOL_NAMES: Set<String> = setOf(START_CODING_SESSION.name, STOP_CODING_SESSION.name)

        /**
         * Names of the coding tools routed to the coding tool executor (the
         * whole family except the gate-handled pair). The single source for
         * executor routing (ENC-985).
         */
        val EXECUTOR_BACKED_CODING_TOOL_NAME_SET: Set<String> =
            CODING_TOOL_NAMES.filterTo(linkedSetOf()) { it !in GATE_HANDLED_CODING_TOOL_NAMES }

        /**
         * Every tool registry generation must cover: chat tools, profile-analysis
         * tools, pseudo-tools. Lazy: eager init would create a class-init cycle
         * (ProfileAnalysisTools would read the still-null ALL_PROFILE_TOOLS).
         */
        val ALL_GENERATED_TOOLS: List<ToolDefinition> by lazy {
            ALL_TOOLS + ProfileAnalysisTools.ALL_PROFILE_TOOLS + PSEUDO_TOOLS
        }

        fun fromName(name: String): ToolDefinition? = ALL_TOOLS.find { it.name == name }

        fun fromNameInGenerationScope(name: String): ToolDefinition? =
            fromName(name) ?: ProfileAnalysisTools.fromName(name) ?: GENERATE_ARTIFACT.takeIf { it.name == name }

        /** True when [names] contains any member of the coding family. */
        fun hasCodingFamily(names: Collection<String>): Boolean = names.any { it in CODING_TOOL_NAME_SET }

        /**
         * ENC-974 family-expansion policy: when [activatedNames] contains any coding
         * tool, append the remaining family in [CODING_TOOL_NAMES] order (matched names
         * first), so discovering one coding tool activates the whole family. Non-coding
         * activations pass through unchanged. Idempotent beyond caller de-duplication.
         */
        fun expandCodingFamily(activatedNames: List<String>): List<String> =
            if (!hasCodingFamily(activatedNames)) activatedNames
            else activatedNames + CODING_TOOL_NAMES.filterNot { it in activatedNames.toSet() }

        /**
         * Transitive prerequisite closure of [toolNames] (ENC-1318). Preserves
         * caller-provided names first (de-duplicated in order), then appends any
         * missing prerequisite tools discovered via BFS over [ToolDefinition.prerequisites].
         * Unknown tool names pass through unchanged with no edges.
         */
        fun prerequisiteClosure(toolNames: Collection<String>): List<String> {
            val result = LinkedHashSet<String>()
            val queue = ArrayDeque<String>()
            for (name in toolNames) {
                if (result.add(name)) {
                    queue.addLast(name)
                }
            }
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                val def = fromName(current) ?: continue
                for (prereq in def.prerequisites) {
                    if (result.add(prereq)) {
                        queue.addLast(prereq)
                    }
                }
            }
            return result.toList()
        }

        /**
         * Expands [names] to full atomic family bundles plus transitive
         * [prerequisites] (ENC-1318). Preserves caller-provided order first
         * (de-duplicated), then appends missing sibling members of any touched
         * family, then closes over [ToolDefinition.prerequisites]. Unknown
         * extension/MCP names pass through unchanged. Idempotent.
         */
        fun expandFamiliesAndPrerequisites(names: Collection<String>): List<String> {
            val result = LinkedHashSet<String>()
            names.forEach { result.add(it) }
            ATOMIC_FAMILY_BUNDLES.forEach { family ->
                if (names.any { it in family }) {
                    result.addAll(family)
                }
            }
            return prerequisiteClosure(result)
        }

        private fun List<ToolDefinition>.toolNamesInCategory(category: ToolCategory): Set<String> =
            filter { category in it.categories }.mapTo(linkedSetOf()) { it.name }
    }
}

private fun JsonObject.firstEnumValue(): JsonElement? = (this["enum"] as? JsonArray)?.firstOrNull()

private fun JsonElement.exampleLiteral(): String =
    when (this) {
        is JsonPrimitive -> content
        else -> toString()
    }
