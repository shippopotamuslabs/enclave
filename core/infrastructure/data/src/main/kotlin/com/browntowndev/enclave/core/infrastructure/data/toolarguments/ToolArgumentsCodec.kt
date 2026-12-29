package com.browntowndev.enclave.core.infrastructure.data.toolarguments

import com.browntowndev.enclave.domain.model.inference.GenerateArtifactParams
import com.browntowndev.enclave.domain.model.inference.ProfileAnalysisTools
import com.browntowndev.enclave.domain.model.inference.ToolArgumentsJsonNormalizer
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import com.browntowndev.enclave.domain.model.inference.ToolSchema
import com.browntowndev.enclave.domain.model.inference.ToolSchemaGenerator
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Infrastructure-owned codec for tool-argument JSON (ENC-686).
 *
 * This is the only place tool arguments are (de)serialized with kotlinx:
 * argument JSON is a wire format owned by the tool-execution layer, so the
 * @Serializable DTOs in this package mirror the plain domain params and
 * this codec maps between them. Decoding first runs the schema-driven
 * [ToolArgumentsJsonNormalizer] (string-boolean coercion, blank/null
 * optional dropping) exactly as the former domain decoder did, then decodes
 * with ignoreUnknownKeys / encodeDefaults / explicitNulls=false /
 * coerceInputValues=true.
 *
 * Hosted in :core:infrastructure:data because that is where the tool
 * executors live; :core:infrastructure:inference and :core:application
 * synthesize argument JSON with JsonObject builders instead (they must not
 * depend on this module), and feature code consumes already-decoded params.
 */
object ToolArgumentsCodec {
    const val GENERATE_ARTIFACT_TOOL_NAME = "generate_artifact"

    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
            coerceInputValues = true
        }

    private val delegate = ToolArgumentsCodecDelegate(json = json)

    private val generateArtifactSchema: ToolSchema by lazy {
        ToolSchemaGenerator.generateSchema(GenerateArtifactParams::class)
    }

    fun decode(request: ToolCallRequest): ToolParameters = request.parameters ?: decode(request.toolName, request.argumentsJson)

    // ENC-943 (CyclomaticComplexMethod, complexity 15): per-tool-name argument decoding dispatch; grouping rejected: extraction would scatter this cohesive declaration.
    @Suppress("CyclomaticComplexMethod")
    fun decode(
        toolName: String,
        argumentsJson: String,
    ): ToolParameters {
        val definition =
            ToolDefinition.fromName(toolName) ?: ProfileAnalysisTools.fromName(toolName)
        require(definition != null || toolName == GENERATE_ARTIFACT_TOOL_NAME) { "Unknown tool: $toolName" }
        val normalized =
            ToolArgumentsJsonNormalizer.normalize(
                definition?.schema ?: generateArtifactSchema,
                argumentsJson,
            )
        return when (toolName) {
            ToolDefinition.WEB_SEARCH.name -> json.decodeFromString<WebSearchParamsDto>(normalized).toDomain()
            ToolDefinition.WEB_EXTRACT.name -> json.decodeFromString<WebExtractParamsDto>(normalized).toDomain()
            ToolDefinition.ATTACHED_IMAGE_INSPECT.name ->
                json.decodeFromString<AttachedImageInspectParamsDto>(normalized).toDomain()
            ToolDefinition.SEARCH_CHAT_HISTORY.name ->
                json.decodeFromString<SearchChatHistoryParamsDto>(normalized).toDomain()
            ToolDefinition.SEARCH_CHAT.name -> json.decodeFromString<SearchChatParamsDto>(normalized).toDomain()
            ToolDefinition.GET_MESSAGE_CONTEXT.name ->
                json.decodeFromString<GetMessageContextParamsDto>(normalized).toDomain()
            ToolDefinition.MANAGE_MEMORIES.name -> json.decodeFromString<ManageMemoriesParamsDto>(normalized).toDomain()
            ToolDefinition.START_ARTIFACT.name -> json.decodeFromString<StartArtifactParamsDto>(normalized).toDomain()
            ToolDefinition.APPEND_BLOCKS.name -> json.decodeFromString<AppendBlocksParamsDto>(normalized).toDomain()
            ToolDefinition.SEARCH_CURRENT_ARTIFACT.name ->
                json.decodeFromString<SearchArtifactParamsDto>(normalized).toDomain()
            ToolDefinition.SEARCH_LIBRARY.name -> json.decodeFromString<SearchLibraryParamsDto>(normalized).toDomain()
            ToolDefinition.LIST_LIBRARY_DOCUMENTS.name ->
                json.decodeFromString<ListLibraryDocumentsParamsDto>(normalized).toDomain()
            ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name ->
                json.decodeFromString<AttachLibraryDocumentParamsDto>(normalized).toDomain()
            else -> delegate.decodeSecondToolGroup(toolName, normalized)
        }
    }

    fun decodeGenerateArtifactArguments(argumentsJson: String): GenerateArtifactParams {
        val normalized = ToolArgumentsJsonNormalizer.normalize(generateArtifactSchema, argumentsJson)
        return json.decodeFromString<GenerateArtifactParamsDto>(normalized).toDomain()
    }

    fun encodeGenerateArtifactArguments(params: GenerateArtifactParams): String =
        json.encodeToString(GenerateArtifactParamsDto.fromDomain(params))

    @Suppress("CyclomaticComplexMethod")
    fun encode(params: ToolParameters): String = delegate.encodeCoreParams(params)
}
