package com.browntowndev.enclave.core.infrastructure.data.toolarguments

import com.browntowndev.enclave.domain.model.inference.AppendBlocksParams
import com.browntowndev.enclave.domain.model.inference.CodingSessionStatusParams
import com.browntowndev.enclave.domain.model.inference.EditFileParams
import com.browntowndev.enclave.domain.model.inference.KillProcessParams
import com.browntowndev.enclave.domain.model.inference.ListCodingEnvironmentsParams
import com.browntowndev.enclave.domain.model.inference.ListProcessesParams
import com.browntowndev.enclave.domain.model.inference.ReadFileParams
import com.browntowndev.enclave.domain.model.inference.ReadProcessLogParams
import com.browntowndev.enclave.domain.model.inference.RunCommandParams
import com.browntowndev.enclave.domain.model.inference.SetCodingTodosParams
import com.browntowndev.enclave.domain.model.inference.StartCodingSessionParams
import com.browntowndev.enclave.domain.model.inference.StopCodingSessionParams
import com.browntowndev.enclave.domain.model.inference.WriteFileParams
import com.browntowndev.enclave.domain.model.inference.AttachedImageInspectParams
import com.browntowndev.enclave.domain.model.inference.GenerateArtifactParams
import com.browntowndev.enclave.domain.model.inference.GenerateImageToolParams
import com.browntowndev.enclave.domain.model.inference.GenerateMusicToolParams
import com.browntowndev.enclave.domain.model.inference.GenerateVideoToolParams
import com.browntowndev.enclave.domain.model.inference.GetMessageContextParams
import com.browntowndev.enclave.domain.model.inference.ListConversationsParams
import com.browntowndev.enclave.domain.model.inference.ManageMemoriesParams
import com.browntowndev.enclave.domain.model.inference.ProfileAnalysisTools
import com.browntowndev.enclave.domain.model.inference.ReadContextReferenceParams
import com.browntowndev.enclave.domain.model.inference.ReadConversationParams
import com.browntowndev.enclave.domain.model.inference.ReadFindingsParams
import com.browntowndev.enclave.domain.model.inference.RecordFindingParams
import com.browntowndev.enclave.domain.model.inference.SearchArtifactParams
import com.browntowndev.enclave.domain.model.inference.SearchChatHistoryParams
import com.browntowndev.enclave.domain.model.inference.SearchChatParams
import com.browntowndev.enclave.domain.model.inference.SearchConversationsParams
import com.browntowndev.enclave.domain.model.inference.SearchToolsParams
import com.browntowndev.enclave.domain.model.inference.StartArtifactParams
import com.browntowndev.enclave.domain.model.inference.ToolArgumentsJsonNormalizer
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import com.browntowndev.enclave.domain.model.inference.ToolSchema
import com.browntowndev.enclave.domain.model.inference.ToolSchemaGenerator
import com.browntowndev.enclave.domain.model.inference.WebExtractParams
import com.browntowndev.enclave.domain.model.inference.WebSearchParams
import com.browntowndev.enclave.domain.model.inference.XGetThreadParams
import com.browntowndev.enclave.domain.model.inference.XMentionSearchParams
import com.browntowndev.enclave.domain.model.inference.XSearchParams
import com.browntowndev.enclave.domain.model.inference.XTrendingParams
import com.browntowndev.enclave.domain.model.inference.XUserTweetsParams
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

    private val generateArtifactSchema: ToolSchema by lazy {
        ToolSchemaGenerator.generateSchema(GenerateArtifactParams::class)
    }

    fun decode(request: ToolCallRequest): ToolParameters = request.parameters ?: decode(request.toolName, request.argumentsJson)

    @Suppress("CyclomaticComplexMethod", "TooManyFunctions")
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
            else -> decodeSecondToolGroup(toolName, normalized)
        }
    }

    private fun decodeSecondToolGroup(
        toolName: String,
        normalized: String,
    ): ToolParameters =
        when (toolName) {
            ToolDefinition.X_SEARCH.name -> json.decodeFromString<XSearchParamsDto>(normalized).toDomain()
            ToolDefinition.GENERATE_IMAGE.name -> json.decodeFromString<GenerateImageToolParamsDto>(normalized).toDomain()
            ToolDefinition.GENERATE_VIDEO.name -> json.decodeFromString<GenerateVideoToolParamsDto>(normalized).toDomain()
            ToolDefinition.GENERATE_MUSIC.name -> json.decodeFromString<GenerateMusicToolParamsDto>(normalized).toDomain()
            ToolDefinition.X_GET_THREAD.name -> json.decodeFromString<XGetThreadParamsDto>(normalized).toDomain()
            ToolDefinition.X_TRENDING.name -> json.decodeFromString<XTrendingParamsDto>(normalized).toDomain()
            ToolDefinition.X_USER_TWEETS.name -> json.decodeFromString<XUserTweetsParamsDto>(normalized).toDomain()
            ToolDefinition.X_MENTION_SEARCH.name -> json.decodeFromString<XMentionSearchParamsDto>(normalized).toDomain()
            ToolDefinition.SEARCH_TOOLS.name -> json.decodeFromString<SearchToolsParamsDto>(normalized).toDomain()
            ToolDefinition.READ_CONTEXT_REFERENCE.name ->
                json.decodeFromString<ReadContextReferenceParamsDto>(normalized).toDomain()
            else -> decodeCodingToolGroup(toolName, normalized)
        }

    private fun decodeCodingToolGroup(
        toolName: String,
        normalized: String,
    ): ToolParameters =
        when (toolName) {
            ToolDefinition.START_CODING_SESSION.name ->
                json.decodeFromString<StartCodingSessionParamsDto>(normalized).toDomain()
            ToolDefinition.RUN_COMMAND.name -> json.decodeFromString<RunCommandParamsDto>(normalized).toDomain()
            ToolDefinition.READ_FILE.name -> json.decodeFromString<ReadFileParamsDto>(normalized).toDomain()
            ToolDefinition.WRITE_FILE.name -> json.decodeFromString<WriteFileParamsDto>(normalized).toDomain()
            ToolDefinition.EDIT_FILE.name -> json.decodeFromString<EditFileParamsDto>(normalized).toDomain()
            ToolDefinition.LIST_CODING_ENVIRONMENTS.name ->
                json.decodeFromString<ListCodingEnvironmentsParamsDto>(normalized).toDomain()
            else -> decodeRemainingCodingTools(toolName, normalized)
        }

    private fun decodeRemainingCodingTools(
        toolName: String,
        normalized: String,
    ): ToolParameters =
        when (toolName) {
            ToolDefinition.LIST_PROCESSES.name -> json.decodeFromString<ListProcessesParamsDto>(normalized).toDomain()
            ToolDefinition.READ_PROCESS_LOG.name ->
                json.decodeFromString<ReadProcessLogParamsDto>(normalized).toDomain()
            ToolDefinition.KILL_PROCESS.name -> json.decodeFromString<KillProcessParamsDto>(normalized).toDomain()
            ToolDefinition.CODING_SESSION_STATUS.name ->
                json.decodeFromString<CodingSessionStatusParamsDto>(normalized).toDomain()
            ToolDefinition.SET_CODING_TODOS.name -> json.decodeFromString<SetCodingTodosParamsDto>(normalized).toDomain()
            ToolDefinition.STOP_CODING_SESSION.name ->
                json.decodeFromString<StopCodingSessionParamsDto>(normalized).toDomain()
            else -> decodeProfileToolGroup(toolName, normalized)
        }

    private fun decodeProfileToolGroup(
        toolName: String,
        normalized: String,
    ): ToolParameters =
        when (toolName) {
            ProfileAnalysisTools.LIST_CONVERSATIONS.name ->
                json.decodeFromString<ListConversationsParamsDto>(normalized).toDomain()
            ProfileAnalysisTools.READ_CONVERSATION.name ->
                json.decodeFromString<ReadConversationParamsDto>(normalized).toDomain()
            ProfileAnalysisTools.SEARCH_CONVERSATIONS.name ->
                json.decodeFromString<SearchConversationsParamsDto>(normalized).toDomain()
            ProfileAnalysisTools.RECORD_FINDING.name -> json.decodeFromString<RecordFindingParamsDto>(normalized).toDomain()
            ProfileAnalysisTools.READ_FINDINGS.name -> json.decodeFromString<ReadFindingsParamsDto>(normalized).toDomain()
            GENERATE_ARTIFACT_TOOL_NAME -> decodeGenerateArtifactArguments(normalized)
            else -> throw IllegalArgumentException("Unknown tool: $toolName")
        }

    fun decodeGenerateArtifactArguments(argumentsJson: String): GenerateArtifactParams {
        val normalized = ToolArgumentsJsonNormalizer.normalize(generateArtifactSchema, argumentsJson)
        return json.decodeFromString<GenerateArtifactParamsDto>(normalized).toDomain()
    }

    fun encodeGenerateArtifactArguments(params: GenerateArtifactParams): String =
        json.encodeToString(GenerateArtifactParamsDto.fromDomain(params))

    @Suppress("CyclomaticComplexMethod")
    fun encode(params: ToolParameters): String = encodeCoreParams(params)

    private fun encodeCoreParams(params: ToolParameters): String =
        when (params) {
            is WebSearchParams ->
                json.encodeToString(WebSearchParamsDto.fromDomain(params))
            is WebExtractParams ->
                json.encodeToString(WebExtractParamsDto.fromDomain(params))
            is XSearchParams ->
                json.encodeToString(XSearchParamsDto.fromDomain(params))
            is AttachedImageInspectParams ->
                json.encodeToString(AttachedImageInspectParamsDto.fromDomain(params))
            is SearchChatHistoryParams ->
                json.encodeToString(SearchChatHistoryParamsDto.fromDomain(params))
            is SearchChatParams ->
                json.encodeToString(SearchChatParamsDto.fromDomain(params))
            is GetMessageContextParams ->
                json.encodeToString(GetMessageContextParamsDto.fromDomain(params))
            is ManageMemoriesParams ->
                json.encodeToString(ManageMemoriesParamsDto.fromDomain(params))
            is XGetThreadParams ->
                json.encodeToString(XGetThreadParamsDto.fromDomain(params))
            is XTrendingParams ->
                json.encodeToString(XTrendingParamsDto.fromDomain(params))
            else -> encodeMediaParams(params)
        }

    private fun encodeMediaParams(params: ToolParameters): String =
        when (params) {
            is XUserTweetsParams ->
                json.encodeToString(XUserTweetsParamsDto.fromDomain(params))
            is XMentionSearchParams ->
                json.encodeToString(XMentionSearchParamsDto.fromDomain(params))
            is StartArtifactParams ->
                json.encodeToString(StartArtifactParamsDto.fromDomain(params))
            is AppendBlocksParams ->
                json.encodeToString(AppendBlocksParamsDto.fromDomain(params))
            is SearchArtifactParams ->
                json.encodeToString(SearchArtifactParamsDto.fromDomain(params))
            is GenerateImageToolParams ->
                json.encodeToString(GenerateImageToolParamsDto.fromDomain(params))
            is GenerateVideoToolParams ->
                json.encodeToString(GenerateVideoToolParamsDto.fromDomain(params))
            is GenerateMusicToolParams ->
                json.encodeToString(GenerateMusicToolParamsDto.fromDomain(params))
            is SearchToolsParams ->
                json.encodeToString(SearchToolsParamsDto.fromDomain(params))
            is ReadContextReferenceParams ->
                json.encodeToString(ReadContextReferenceParamsDto.fromDomain(params))
            else -> encodeProfileParams(params)
        }

    private fun encodeProfileParams(params: ToolParameters): String =
        when (params) {
            is ListConversationsParams ->
                json.encodeToString(ListConversationsParamsDto.fromDomain(params))
            is ReadConversationParams ->
                json.encodeToString(ReadConversationParamsDto.fromDomain(params))
            is SearchConversationsParams ->
                json.encodeToString(SearchConversationsParamsDto.fromDomain(params))
            is RecordFindingParams ->
                json.encodeToString(RecordFindingParamsDto.fromDomain(params))
            is ReadFindingsParams ->
                json.encodeToString(ReadFindingsParamsDto.fromDomain(params))
            is StartCodingSessionParams ->
                json.encodeToString(StartCodingSessionParamsDto.fromDomain(params))
            is RunCommandParams -> json.encodeToString(RunCommandParamsDto.fromDomain(params))
            is ReadFileParams -> json.encodeToString(ReadFileParamsDto.fromDomain(params))
            is WriteFileParams -> json.encodeToString(WriteFileParamsDto.fromDomain(params))
            is EditFileParams -> json.encodeToString(EditFileParamsDto.fromDomain(params))
            else -> encodeCodingParams(params)
        }

    private fun encodeCodingParams(params: ToolParameters): String =
        when (params) {
            is ListCodingEnvironmentsParams -> json.encodeToString(ListCodingEnvironmentsParamsDto.fromDomain())
            is ListProcessesParams -> json.encodeToString(ListProcessesParamsDto.fromDomain())
            is ReadProcessLogParams -> json.encodeToString(ReadProcessLogParamsDto.fromDomain(params))
            is KillProcessParams -> json.encodeToString(KillProcessParamsDto.fromDomain(params))
            is CodingSessionStatusParams -> json.encodeToString(CodingSessionStatusParamsDto.fromDomain())
            is SetCodingTodosParams -> json.encodeToString(SetCodingTodosParamsDto.fromDomain(params))
            is StopCodingSessionParams -> json.encodeToString(StopCodingSessionParamsDto.fromDomain())
            is GenerateArtifactParams -> encodeGenerateArtifactArguments(params)
            else -> throw IllegalArgumentException("Unsupported tool parameters: ${params::class.java.name}")
        }
}
