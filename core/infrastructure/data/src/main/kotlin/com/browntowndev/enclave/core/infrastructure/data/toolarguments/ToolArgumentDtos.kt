package com.browntowndev.enclave.core.infrastructure.data.toolarguments

import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.inference.AppendBlocksParams
import com.browntowndev.enclave.domain.model.inference.AttachLibraryDocumentParams
import com.browntowndev.enclave.domain.model.inference.AttachedImageInspectParams
import com.browntowndev.enclave.domain.model.inference.CodingSessionStatusParams
import com.browntowndev.enclave.domain.model.inference.EditFileParams
import com.browntowndev.enclave.domain.model.inference.ExtractDepth
import com.browntowndev.enclave.domain.model.inference.ExtractFormat
import com.browntowndev.enclave.domain.model.inference.FindingCategory
import com.browntowndev.enclave.domain.model.inference.GenerateArtifactParams
import com.browntowndev.enclave.domain.model.inference.GenerateImageToolParams
import com.browntowndev.enclave.domain.model.inference.GenerateMusicToolParams
import com.browntowndev.enclave.domain.model.inference.GenerateVideoToolParams
import com.browntowndev.enclave.domain.model.inference.GetMessageContextParams
import com.browntowndev.enclave.domain.model.inference.KillProcessParams
import com.browntowndev.enclave.domain.model.inference.ListCodingEnvironmentsParams
import com.browntowndev.enclave.domain.model.inference.ListConversationsParams
import com.browntowndev.enclave.domain.model.inference.ListLibraryDocumentsParams
import com.browntowndev.enclave.domain.model.inference.ListProcessesParams
import com.browntowndev.enclave.domain.model.inference.ManageMemoriesParams
import com.browntowndev.enclave.domain.model.inference.MemoryAction
import com.browntowndev.enclave.domain.model.inference.ReadContextReferenceParams
import com.browntowndev.enclave.domain.model.inference.ReadConversationParams
import com.browntowndev.enclave.domain.model.inference.ReadFileParams
import com.browntowndev.enclave.domain.model.inference.ReadFindingsParams
import com.browntowndev.enclave.domain.model.inference.ReadProcessLogParams
import com.browntowndev.enclave.domain.model.inference.RecordFindingParams
import com.browntowndev.enclave.domain.model.inference.RunCommandParams
import com.browntowndev.enclave.domain.model.inference.SearchArtifactParams
import com.browntowndev.enclave.domain.model.inference.SearchChatHistoryParams
import com.browntowndev.enclave.domain.model.inference.SearchLibraryParams
import com.browntowndev.enclave.domain.model.inference.SearchChatParams
import com.browntowndev.enclave.domain.model.inference.SearchConversationsParams
import com.browntowndev.enclave.domain.model.inference.SearchToolsParams
import com.browntowndev.enclave.domain.model.inference.SetCodingTodosParams
import com.browntowndev.enclave.domain.model.inference.StartArtifactParams
import com.browntowndev.enclave.domain.model.inference.StartCodingSessionParams
import com.browntowndev.enclave.domain.model.inference.StopCodingSessionParams
import com.browntowndev.enclave.domain.model.inference.WebExtractParams
import com.browntowndev.enclave.domain.model.inference.WebSearchParams
import com.browntowndev.enclave.domain.model.inference.WriteFileParams
import com.browntowndev.enclave.domain.model.inference.XGetThreadParams
import com.browntowndev.enclave.domain.model.inference.XMentionSearchParams
import com.browntowndev.enclave.domain.model.inference.XSearchParams
import com.browntowndev.enclave.domain.model.inference.XSortOrder
import com.browntowndev.enclave.domain.model.inference.XTrendingParams
import com.browntowndev.enclave.domain.model.inference.XUserTweetsParams
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * Wire DTOs for tool-argument JSON (ENC-686).
 *
 * These types are the only representation the kotlinx serializer sees for
 * tool arguments: domain params stay plain Kotlin and are mapped to/from
 * these DTOs by [ToolArgumentsCodec]. Field names and defaults mirror the
 * domain params exactly so the wire shape (keys, defaults, enum spellings)
 * is unchanged. Nested domain enums keep their built-in enum serializer.
 */

@Serializable
internal data class WebSearchParamsDto(
    val query: String,
) {
    fun toDomain(): WebSearchParams = WebSearchParams(query = query)

    companion object {
        fun fromDomain(params: WebSearchParams): WebSearchParamsDto = WebSearchParamsDto(query = params.query)
    }
}

@Serializable
internal data class WebExtractParamsDto(
    val urls: List<String>,
    val extract_depth: ExtractDepth = ExtractDepth.basic,
    val format: ExtractFormat = ExtractFormat.markdown,
) {
    fun toDomain(): WebExtractParams = WebExtractParams(urls = urls, extract_depth = extract_depth, format = format)

    companion object {
        fun fromDomain(params: WebExtractParams): WebExtractParamsDto =
            WebExtractParamsDto(urls = params.urls, extract_depth = params.extract_depth, format = params.format)
    }
}

@Serializable
internal data class XSearchParamsDto(
    val keywords: List<String>? = null,
    val any_keywords: List<String>? = null,
    val exclude_keywords: List<String>? = null,
    val phrases: List<String>? = null,
    val hashtags: List<String>? = null,
    val mentions: List<String>? = null,
    val from_user: String? = null,
    val to_user: String? = null,
    val has_geo: Boolean = false,
    val has_media: Boolean = false,
    val place_country: String? = null,
    val has_images: Boolean = false,
    val has_videos: Boolean = false,
    val has_links: Boolean = false,
    val language: String? = "en",
    val sort_order: XSortOrder = XSortOrder.relevancy,
    val include_replies: Boolean = false,
    val query: String? = null,
) {
    fun toDomain(): XSearchParams =
        XSearchParams(
            keywords = keywords,
            any_keywords = any_keywords,
            exclude_keywords = exclude_keywords,
            phrases = phrases,
            hashtags = hashtags,
            mentions = mentions,
            from_user = from_user,
            to_user = to_user,
            has_geo = has_geo,
            has_media = has_media,
            place_country = place_country,
            has_images = has_images,
            has_videos = has_videos,
            has_links = has_links,
            language = language,
            sort_order = sort_order,
            include_replies = include_replies,
            query = query,
        )

    companion object {
        fun fromDomain(params: XSearchParams): XSearchParamsDto =
            XSearchParamsDto(
                keywords = params.keywords,
                any_keywords = params.any_keywords,
                exclude_keywords = params.exclude_keywords,
                phrases = params.phrases,
                hashtags = params.hashtags,
                mentions = params.mentions,
                from_user = params.from_user,
                to_user = params.to_user,
                has_geo = params.has_geo,
                has_media = params.has_media,
                place_country = params.place_country,
                has_images = params.has_images,
                has_videos = params.has_videos,
                has_links = params.has_links,
                language = params.language,
                sort_order = params.sort_order,
                include_replies = params.include_replies,
                query = params.query,
            )
    }
}

@Serializable
internal data class AttachedImageInspectParamsDto(
    val question: String,
) {
    fun toDomain(): AttachedImageInspectParams = AttachedImageInspectParams(question = question)

    companion object {
        fun fromDomain(params: AttachedImageInspectParams): AttachedImageInspectParamsDto =
            AttachedImageInspectParamsDto(question = params.question)
    }
}

@Serializable
internal data class SearchChatHistoryParamsDto(
    val queries: List<String> = emptyList(),
    val query: String? = null,
) {
    fun toDomain(): SearchChatHistoryParams = SearchChatHistoryParams(queries = queries, query = query)

    companion object {
        fun fromDomain(params: SearchChatHistoryParams): SearchChatHistoryParamsDto =
            SearchChatHistoryParamsDto(queries = params.queries, query = params.query)
    }
}

@Serializable
internal data class SearchChatParamsDto(
    val chat_id: String,
    val query: String,
) {
    fun toDomain(): SearchChatParams = SearchChatParams(chat_id = chat_id, query = query)

    companion object {
        fun fromDomain(params: SearchChatParams): SearchChatParamsDto = SearchChatParamsDto(chat_id = params.chat_id, query = params.query)
    }
}

@Serializable
internal data class GetMessageContextParamsDto(
    val message_id: String,
    val before: Int = 5,
    val after: Int = 5,
) {
    fun toDomain(): GetMessageContextParams = GetMessageContextParams(message_id = message_id, before = before, after = after)

    companion object {
        fun fromDomain(params: GetMessageContextParams): GetMessageContextParamsDto =
            GetMessageContextParamsDto(message_id = params.message_id, before = params.before, after = params.after)
    }
}

@Serializable
internal data class ManageMemoriesParamsDto(
    val action: MemoryAction,
    val content: String? = null,
    val category: String? = null,
    val id: String? = null,
) {
    fun toDomain(): ManageMemoriesParams = ManageMemoriesParams(action = action, content = content, category = category, id = id)

    companion object {
        fun fromDomain(params: ManageMemoriesParams): ManageMemoriesParamsDto =
            ManageMemoriesParamsDto(action = params.action, content = params.content, category = params.category, id = params.id)
    }
}

@Serializable
internal data class XGetThreadParamsDto(
    val tweet_url: String,
) {
    fun toDomain(): XGetThreadParams = XGetThreadParams(tweet_url = tweet_url)

    companion object {
        fun fromDomain(params: XGetThreadParams): XGetThreadParamsDto = XGetThreadParamsDto(tweet_url = params.tweet_url)
    }
}

@Serializable
internal data class XTrendingParamsDto(
    val location: String = "worldwide",
) {
    fun toDomain(): XTrendingParams = XTrendingParams(location = location)

    companion object {
        fun fromDomain(params: XTrendingParams): XTrendingParamsDto = XTrendingParamsDto(location = params.location)
    }
}

@Serializable
internal data class XUserTweetsParamsDto(
    val username: String,
    val search_text: String? = null,
    val next_token: String? = null,
    val pagination_source: String? = null,
    val max_results: Int = 10,
) {
    fun toDomain(): XUserTweetsParams =
        XUserTweetsParams(
            username = username,
            search_text = search_text,
            next_token = next_token,
            pagination_source = pagination_source,
            max_results = max_results,
        )

    companion object {
        fun fromDomain(params: XUserTweetsParams): XUserTweetsParamsDto =
            XUserTweetsParamsDto(
                username = params.username,
                search_text = params.search_text,
                next_token = params.next_token,
                pagination_source = params.pagination_source,
                max_results = params.max_results,
            )
    }
}

@Serializable
internal data class XMentionSearchParamsDto(
    val username: String,
    val search_text: String,
    val next_token: String? = null,
) {
    fun toDomain(): XMentionSearchParams = XMentionSearchParams(username = username, search_text = search_text, next_token = next_token)

    companion object {
        fun fromDomain(params: XMentionSearchParams): XMentionSearchParamsDto =
            XMentionSearchParamsDto(username = params.username, search_text = params.search_text, next_token = params.next_token)
    }
}

@Serializable
internal data class StartArtifactParamsDto(
    val title: String,
    val author: String? = null,
) {
    fun toDomain(): StartArtifactParams = StartArtifactParams(title = title, author = author)

    companion object {
        fun fromDomain(params: StartArtifactParams): StartArtifactParamsDto =
            StartArtifactParamsDto(title = params.title, author = params.author)
    }
}

@Serializable
internal data class AppendBlocksParamsDto(
    val artifactId: String,
    val blocks: List<JsonElement>,
    val isComplete: Boolean = false,
) {
    fun toDomain(): AppendBlocksParams = AppendBlocksParams(artifactId = artifactId, blocks = blocks, isComplete = isComplete)

    companion object {
        fun fromDomain(params: AppendBlocksParams): AppendBlocksParamsDto =
            AppendBlocksParamsDto(artifactId = params.artifactId, blocks = params.blocks, isComplete = params.isComplete)
    }
}

@Serializable
internal data class SearchArtifactParamsDto(
    val artifactId: String,
    val query: String,
) {
    fun toDomain(): SearchArtifactParams = SearchArtifactParams(artifactId = artifactId, query = query)

    companion object {
        fun fromDomain(params: SearchArtifactParams): SearchArtifactParamsDto =
            SearchArtifactParamsDto(artifactId = params.artifactId, query = params.query)
    }
}

@Serializable
internal data class GenerateImageToolParamsDto(
    val prompt: String,
    val aspect_ratio: String = "1:1",
    val quality: String = "speed",
    val count: Int = 1,
) {
    fun toDomain(): GenerateImageToolParams =
        GenerateImageToolParams(prompt = prompt, aspect_ratio = aspect_ratio, quality = quality, count = count)

    companion object {
        fun fromDomain(params: GenerateImageToolParams): GenerateImageToolParamsDto =
            GenerateImageToolParamsDto(
                prompt = params.prompt,
                aspect_ratio = params.aspect_ratio,
                quality = params.quality,
                count = params.count,
            )
    }
}

@Serializable
internal data class GenerateVideoToolParamsDto(
    val prompt: String,
    val aspect_ratio: String = "1:1",
    val quality: String = "speed",
    val duration: Int = 6,
    val resolution: String = "720p",
) {
    fun toDomain(): GenerateVideoToolParams =
        GenerateVideoToolParams(
            prompt = prompt,
            aspect_ratio = aspect_ratio,
            quality = quality,
            duration = duration,
            resolution = resolution,
        )

    companion object {
        fun fromDomain(params: GenerateVideoToolParams): GenerateVideoToolParamsDto =
            GenerateVideoToolParamsDto(
                prompt = params.prompt,
                aspect_ratio = params.aspect_ratio,
                quality = params.quality,
                duration = params.duration,
                resolution = params.resolution,
            )
    }
}

@Serializable
internal data class GenerateMusicToolParamsDto(
    val prompt: String,
    val duration: Int = 30,
) {
    fun toDomain(): GenerateMusicToolParams = GenerateMusicToolParams(prompt = prompt, duration = duration)

    companion object {
        fun fromDomain(params: GenerateMusicToolParams): GenerateMusicToolParamsDto =
            GenerateMusicToolParamsDto(prompt = params.prompt, duration = params.duration)
    }
}

@Serializable
internal data class SearchToolsParamsDto(
    val capability: String,
    val limit: Int? = null,
) {
    fun toDomain(): SearchToolsParams = SearchToolsParams(capability = capability, limit = limit)

    companion object {
        fun fromDomain(params: SearchToolsParams): SearchToolsParamsDto =
            SearchToolsParamsDto(capability = params.capability, limit = params.limit)
    }
}

@Serializable
internal data class ReadContextReferenceParamsDto(
    val reference_id: String,
) {
    fun toDomain(): ReadContextReferenceParams = ReadContextReferenceParams(reference_id = reference_id)

    companion object {
        fun fromDomain(params: ReadContextReferenceParams): ReadContextReferenceParamsDto =
            ReadContextReferenceParamsDto(reference_id = params.reference_id)
    }
}

@Serializable
internal data class ListConversationsParamsDto(
    val page: Int = 1,
    val page_size: Int = 20,
    val min_score: Float? = null,
) {
    fun toDomain(): ListConversationsParams = ListConversationsParams(page = page, page_size = page_size, min_score = min_score)

    companion object {
        fun fromDomain(params: ListConversationsParams): ListConversationsParamsDto =
            ListConversationsParamsDto(page = params.page, page_size = params.page_size, min_score = params.min_score)
    }
}

@Serializable
internal data class ReadConversationParamsDto(
    val conversation_id: String,
    val page: Int = 1,
) {
    fun toDomain(): ReadConversationParams = ReadConversationParams(conversation_id = conversation_id, page = page)

    companion object {
        fun fromDomain(params: ReadConversationParams): ReadConversationParamsDto =
            ReadConversationParamsDto(conversation_id = params.conversation_id, page = params.page)
    }
}

@Serializable
internal data class SearchConversationsParamsDto(
    val query: String,
    val limit: Int = 5,
) {
    fun toDomain(): SearchConversationsParams = SearchConversationsParams(query = query, limit = limit)

    companion object {
        fun fromDomain(params: SearchConversationsParams): SearchConversationsParamsDto =
            SearchConversationsParamsDto(query = params.query, limit = params.limit)
    }
}

@Serializable
internal data class RecordFindingParamsDto(
    val content: String,
    val category: FindingCategory = FindingCategory.EVIDENCE,
) {
    fun toDomain(): RecordFindingParams = RecordFindingParams(content = content, category = category)

    companion object {
        fun fromDomain(params: RecordFindingParams): RecordFindingParamsDto =
            RecordFindingParamsDto(content = params.content, category = params.category)
    }
}

@Serializable
internal data class ReadFindingsParamsDto(
    val category: FindingCategory? = null,
) {
    fun toDomain(): ReadFindingsParams = ReadFindingsParams(category = category)

    companion object {
        fun fromDomain(params: ReadFindingsParams): ReadFindingsParamsDto = ReadFindingsParamsDto(category = params.category)
    }
}

/**
 * Wire spelling of [GenerateArtifactParams.targetFormat] is the [MimeType] enum name
 * (e.g. "PDF", "WORD"). The DTO carries that spelling as a plain string so the wire
 * shape stays fixed regardless of how [MimeType] itself is (de)serialized; it maps
 * to/from the enum name explicitly.
 */
@Serializable
internal data class GenerateArtifactParamsDto(
    val targetFormat: String = MimeType.PDF.name,
    val title: String,
    val content: String,
) {
    fun toDomain(): GenerateArtifactParams =
        GenerateArtifactParams(targetFormat = MimeType.valueOf(targetFormat), title = title, content = content)

    companion object {
        fun fromDomain(params: GenerateArtifactParams): GenerateArtifactParamsDto =
            GenerateArtifactParamsDto(targetFormat = params.targetFormat.name, title = params.title, content = params.content)
    }
}

@Serializable
internal data class StartCodingSessionParamsDto(
    val environment: String? = null,
    val project: String? = null,
) {
    fun toDomain(): StartCodingSessionParams = StartCodingSessionParams(environment = environment, project = project)

    companion object {
        fun fromDomain(params: StartCodingSessionParams): StartCodingSessionParamsDto =
            StartCodingSessionParamsDto(environment = params.environment, project = params.project)
    }
}

@Serializable
internal data class RunCommandParamsDto(
    val command: String,
    val timeout_ms: Long? = null,
    val background: Boolean = false,
) {
    fun toDomain(): RunCommandParams = RunCommandParams(command = command, timeout_ms = timeout_ms, background = background)

    companion object {
        fun fromDomain(params: RunCommandParams): RunCommandParamsDto =
            RunCommandParamsDto(command = params.command, timeout_ms = params.timeout_ms, background = params.background)
    }
}

@Serializable
internal data class ReadFileParamsDto(
    val path: String,
    val start_line: Int = 1,
    val max_lines: Int? = null,
) {
    fun toDomain(): ReadFileParams = ReadFileParams(path = path, start_line = start_line, max_lines = max_lines)

    companion object {
        fun fromDomain(params: ReadFileParams): ReadFileParamsDto =
            ReadFileParamsDto(path = params.path, start_line = params.start_line, max_lines = params.max_lines)
    }
}

@Serializable
internal data class WriteFileParamsDto(
    val path: String,
    val content: String,
) {
    fun toDomain(): WriteFileParams = WriteFileParams(path = path, content = content)

    companion object {
        fun fromDomain(params: WriteFileParams): WriteFileParamsDto = WriteFileParamsDto(path = params.path, content = params.content)
    }
}

@Serializable
internal data class EditFileParamsDto(
    val path: String,
    val old_text: String,
    val new_text: String,
) {
    fun toDomain(): EditFileParams = EditFileParams(path = path, old_text = old_text, new_text = new_text)

    companion object {
        fun fromDomain(params: EditFileParams): EditFileParamsDto =
            EditFileParamsDto(path = params.path, old_text = params.old_text, new_text = params.new_text)
    }
}

@Serializable
internal class ListCodingEnvironmentsParamsDto {
    fun toDomain(): ListCodingEnvironmentsParams = ListCodingEnvironmentsParams()

    companion object {
        fun fromDomain(): ListCodingEnvironmentsParamsDto = ListCodingEnvironmentsParamsDto()
    }
}

@Serializable
internal class ListProcessesParamsDto {
    fun toDomain(): ListProcessesParams = ListProcessesParams()

    companion object {
        fun fromDomain(): ListProcessesParamsDto = ListProcessesParamsDto()
    }
}

@Serializable
internal data class ReadProcessLogParamsDto(
    val process_id: String,
    val lines: Int? = null,
) {
    fun toDomain(): ReadProcessLogParams = ReadProcessLogParams(process_id = process_id, lines = lines)

    companion object {
        fun fromDomain(params: ReadProcessLogParams): ReadProcessLogParamsDto =
            ReadProcessLogParamsDto(process_id = params.process_id, lines = params.lines)
    }
}

@Serializable
internal data class KillProcessParamsDto(
    val process_id: String,
) {
    fun toDomain(): KillProcessParams = KillProcessParams(process_id = process_id)

    companion object {
        fun fromDomain(params: KillProcessParams): KillProcessParamsDto = KillProcessParamsDto(process_id = params.process_id)
    }
}

@Serializable
internal class CodingSessionStatusParamsDto {
    fun toDomain(): CodingSessionStatusParams = CodingSessionStatusParams()

    companion object {
        fun fromDomain(): CodingSessionStatusParamsDto = CodingSessionStatusParamsDto()
    }
}

@Serializable
internal data class SetCodingTodosParamsDto(
    val todos: List<String>,
) {
    fun toDomain(): SetCodingTodosParams = SetCodingTodosParams(todos = todos)

    companion object {
        fun fromDomain(params: SetCodingTodosParams): SetCodingTodosParamsDto = SetCodingTodosParamsDto(todos = params.todos)
    }
}

@Serializable
internal class StopCodingSessionParamsDto {
    fun toDomain(): StopCodingSessionParams = StopCodingSessionParams()

    companion object {
        fun fromDomain(): StopCodingSessionParamsDto = StopCodingSessionParamsDto()
    }
}

@Serializable
internal data class SearchLibraryParamsDto(
    val query: String,
    val limit: Int = 5,
) {
    fun toDomain(): SearchLibraryParams = SearchLibraryParams(query = query, limit = limit)

    companion object {
        fun fromDomain(params: SearchLibraryParams): SearchLibraryParamsDto =
            SearchLibraryParamsDto(query = params.query, limit = params.limit)
    }
}

@Serializable
internal data class ListLibraryDocumentsParamsDto(
    val limit: Int = 10,
) {
    fun toDomain(): ListLibraryDocumentsParams = ListLibraryDocumentsParams(limit = limit)

    companion object {
        fun fromDomain(params: ListLibraryDocumentsParams): ListLibraryDocumentsParamsDto =
            ListLibraryDocumentsParamsDto(limit = params.limit)
    }
}

@Serializable
internal data class AttachLibraryDocumentParamsDto(
    val item_id: String,
) {
    fun toDomain(): AttachLibraryDocumentParams = AttachLibraryDocumentParams(item_id = item_id)

    companion object {
        fun fromDomain(params: AttachLibraryDocumentParams): AttachLibraryDocumentParamsDto =
            AttachLibraryDocumentParamsDto(item_id = params.item_id)
    }
}
