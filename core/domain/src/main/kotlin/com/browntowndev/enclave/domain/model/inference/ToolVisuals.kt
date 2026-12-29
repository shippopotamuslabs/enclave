package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.util.ToolJsonHelpers

/**
 * Icon glyph slot for a tool card (ENC-1197). Presentation maps each token
 * to a platform icon; domain stays icon-free so a future tool with a known
 * category renders correctly with zero presentation work.
 */
enum class ToolIconToken {
    SEARCH,
    GLOBE,
    ALTERNATE_EMAIL,
    TERMINAL,
    DESCRIPTION,
    HISTORY,
    IMAGE,
    MOVIE,
    MUSIC_NOTE,
    IMAGE_SEARCH,
    LINK,
    EXTENSION,
    BUILD,
}

/** Category tint slot for a tool card (ENC-1197); presentation resolves it to a theme color. */
enum class ToolTintToken {
    INDIGO,
    SKY,
    TEAL,
    GREEN,
    AMBER,
    VIOLET,
    ROSE,
    SLATE,
}

/** What one tool card shows before the record's own summary (ENC-1197). */
data class ToolVisual(
    val icon: ToolIconToken,
    val tint: ToolTintToken,
    val title: String,
    val category: ToolCategory?,
)

/**
 * Derives card visuals from [ToolDefinition] (ENC-1197): icon and tint come
 * from the declared categories, with the two WEB split tools and the three
 * MEDIA tools named by tool, and the title comes from the display name with
 * the trailing ellipsis stripped, a noun-form override where the gerund
 * reads wrong as a name, or a humanized tool name when neither exists.
 * Unknown tools fall back to the wrench ([ToolIconToken.BUILD]).
 */
object ToolVisuals {
    fun forToolName(toolName: String): ToolVisual {
        val definition = ToolDefinition.fromNameInGenerationScope(toolName)
        return if (definition != null) {
            forDefinition(definition)
        } else {
            ToolVisual(
                icon = ToolIconToken.BUILD,
                tint = ToolTintToken.SLATE,
                title = humanizedTitle(toolName),
                category = null,
            )
        }
    }

    fun forDefinition(definition: ToolDefinition): ToolVisual {
        // Declaration order is the category priority for multi-category tools.
        val category = definition.categories.firstOrNull()
        val (icon, tint) = iconAndTintFor(definition, category)
        return ToolVisual(
            icon = icon,
            tint = tint,
            title = titleFor(definition),
            category = category,
        )
    }

    fun titleFor(definition: ToolDefinition): String =
        titleOverrides[definition.name]
            ?: ToolJsonHelpers.strippedDisplayName(definition)
            ?: humanizedTitle(definition.name)

    /** "web_search" -> "Web Search" (title case); blank names keep the raw value. */
    fun humanizedTitle(toolName: String): String {
        val words = toolName.split('_', '-').filter { it.isNotBlank() }
        if (words.isEmpty()) return toolName
        return words.joinToString(" ") { word -> word.replaceFirstChar { it.uppercaseChar() } }
    }

    private fun iconAndTintFor(
        definition: ToolDefinition,
        category: ToolCategory?,
    ): Pair<ToolIconToken, ToolTintToken> =
        when (category) {
            // WEB splits by explicit tool name only: an unlisted future WEB
            // tool falls back to BUILD rather than guessing SEARCH/GLOBE.
            ToolCategory.WEB ->
                when (definition.name) {
                    ToolDefinition.WEB_EXTRACT.name -> ToolIconToken.GLOBE to ToolTintToken.TEAL
                    ToolDefinition.WEB_SEARCH.name -> ToolIconToken.SEARCH to ToolTintToken.SKY
                    else -> ToolIconToken.BUILD to ToolTintToken.SLATE
                }
            ToolCategory.MEDIA -> mediaIconAndTint(definition)
            null -> ToolIconToken.BUILD to ToolTintToken.SLATE
            else -> simpleCategoryIconAndTint(category)
        }

    /** One icon/tint per remaining category; WEB and MEDIA split by tool name above. */
    private fun simpleCategoryIconAndTint(category: ToolCategory): Pair<ToolIconToken, ToolTintToken> =
        when (category) {
            ToolCategory.X, ToolCategory.X_COMPANION ->
                ToolIconToken.ALTERNATE_EMAIL to ToolTintToken.SLATE
            ToolCategory.CODING -> ToolIconToken.TERMINAL to ToolTintToken.GREEN
            ToolCategory.ARTIFACT -> ToolIconToken.DESCRIPTION to ToolTintToken.AMBER
            ToolCategory.MEMORY -> ToolIconToken.HISTORY to ToolTintToken.INDIGO
            ToolCategory.VISION -> ToolIconToken.IMAGE_SEARCH to ToolTintToken.SKY
            ToolCategory.CONTEXT -> ToolIconToken.LINK to ToolTintToken.VIOLET
            ToolCategory.DISCOVERY -> ToolIconToken.EXTENSION to ToolTintToken.AMBER
            ToolCategory.LIBRARY -> ToolIconToken.DESCRIPTION to ToolTintToken.VIOLET
            ToolCategory.WEB, ToolCategory.MEDIA -> ToolIconToken.BUILD to ToolTintToken.SLATE
        }

    // MEDIA splits by explicit tool name only: an unlisted future MEDIA
    // tool falls back to BUILD rather than guessing IMAGE.
    private fun mediaIconAndTint(definition: ToolDefinition): Pair<ToolIconToken, ToolTintToken> =
        when (definition.name) {
            ToolDefinition.GENERATE_VIDEO.name -> ToolIconToken.MOVIE to ToolTintToken.VIOLET
            ToolDefinition.GENERATE_MUSIC.name -> ToolIconToken.MUSIC_NOTE to ToolTintToken.TEAL
            ToolDefinition.GENERATE_IMAGE.name -> ToolIconToken.IMAGE to ToolTintToken.ROSE
            else -> ToolIconToken.BUILD to ToolTintToken.SLATE
        }

    /**
     * Noun-form card titles where the gerund display name reads wrong as a
     * name (ENC-1197). Keyed by tool name; unlisted tools keep their
     * stripped display name.
     */
    private val titleOverrides: Map<String, String> =
        mapOf(
            ToolDefinition.WEB_SEARCH.name to "Web search",
            ToolDefinition.WEB_EXTRACT.name to "Web page",
            ToolDefinition.ATTACHED_IMAGE_INSPECT.name to "Attached image",
            ToolDefinition.SEARCH_CHAT_HISTORY.name to "Chat history",
            ToolDefinition.SEARCH_CHAT.name to "Chat messages",
            ToolDefinition.GET_MESSAGE_CONTEXT.name to "Message context",
            ToolDefinition.MANAGE_MEMORIES.name to "Memories",
            ToolDefinition.START_ARTIFACT.name to "New document",
            ToolDefinition.APPEND_BLOCKS.name to "Document content",
            ToolDefinition.SEARCH_CURRENT_ARTIFACT.name to "Document search",
            ToolDefinition.GENERATE_ARTIFACT.name to "Document",
            ToolDefinition.X_SEARCH.name to "X search",
            ToolDefinition.X_GET_THREAD.name to "X thread",
            ToolDefinition.X_TRENDING.name to "X trends",
            ToolDefinition.X_USER_TWEETS.name to "X user posts",
            ToolDefinition.X_MENTION_SEARCH.name to "X mentions",
            ToolDefinition.GENERATE_IMAGE.name to "Image",
            ToolDefinition.GENERATE_VIDEO.name to "Video",
            ToolDefinition.GENERATE_MUSIC.name to "Music",
            ToolDefinition.SEARCH_TOOLS.name to "Tool discovery",
            ToolDefinition.READ_CONTEXT_REFERENCE.name to "Context reference",
            ToolDefinition.START_CODING_SESSION.name to "Coding session",
            ToolDefinition.LIST_CODING_ENVIRONMENTS.name to "Coding environments",
            ToolDefinition.RUN_COMMAND.name to "Command",
            ToolDefinition.READ_FILE.name to "File read",
            ToolDefinition.WRITE_FILE.name to "File write",
            ToolDefinition.EDIT_FILE.name to "File edit",
            ToolDefinition.LIST_PROCESSES.name to "Processes",
            ToolDefinition.READ_PROCESS_LOG.name to "Process log",
            ToolDefinition.KILL_PROCESS.name to "Process stop",
            ToolDefinition.CODING_SESSION_STATUS.name to "Session status",
            ToolDefinition.SET_CODING_TODOS.name to "Coding todos",
            ToolDefinition.STOP_CODING_SESSION.name to "Coding session stop",
            ToolDefinition.SEARCH_LIBRARY.name to "Library search",
            ToolDefinition.LIST_LIBRARY_DOCUMENTS.name to "Saved documents",
            ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name to "Attached document",
        )
}
