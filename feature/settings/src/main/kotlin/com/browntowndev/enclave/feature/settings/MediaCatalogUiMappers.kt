package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import java.util.Locale

internal const val MEDIA_STATUS_ACTIVE = "active"
internal const val MEDIA_STATUS_DEPRECATED = "deprecated"

private data class MediaCategory(
    val slug: String,
    val task: MediaTask?,
    val filterLabel: String?,
    val chipLabel: String,
    val taskLabel: String?,
)

private val MEDIA_CATEGORIES: List<MediaCategory> =
    listOf(
        MediaCategory(
            slug = "text-to-image",
            task = MediaTask.TEXT_TO_IMAGE,
            filterLabel = "Text to image",
            chipLabel = "Text to image",
            taskLabel = "Text to Image",
        ),
        MediaCategory(
            slug = "image-to-image",
            task = MediaTask.EDIT_IMAGE,
            filterLabel = "Image editing",
            chipLabel = "Image editing",
            taskLabel = "Edit Image",
        ),
        MediaCategory(
            slug = "text-to-video",
            task = MediaTask.TEXT_TO_VIDEO,
            filterLabel = "Text to video",
            chipLabel = "Text to video",
            taskLabel = "Text to Video",
        ),
        MediaCategory(
            slug = "image-to-video",
            task = MediaTask.IMAGE_TO_VIDEO,
            filterLabel = "Image to video",
            chipLabel = "Image to video",
            taskLabel = "Image to Video",
        ),
        MediaCategory(
            slug = "text-to-speech",
            task = null,
            filterLabel = "Text to speech",
            chipLabel = "Text to speech",
            taskLabel = null,
        ),
        MediaCategory(
            slug = "text-to-audio",
            task = null,
            filterLabel = null,
            chipLabel = "Text to audio",
            taskLabel = null,
        ),
        MediaCategory(
            slug = "speech-to-text",
            task = null,
            filterLabel = null,
            chipLabel = "Speech to text",
            taskLabel = null,
        ),
    )

internal val MEDIA_CATEGORY_FILTERS: List<Pair<String?, String>> =
    listOf(null to "All") +
        MEDIA_CATEGORIES.mapNotNull { category -> category.filterLabel?.let { category.slug to it } }

private val MEDIA_CATEGORY_TASKS: Map<String, MediaTask> =
    MEDIA_CATEGORIES.mapNotNull { category -> category.task?.let { category.slug to it } }.toMap()

internal val MEDIA_STATUS_FILTERS: List<Pair<String, String>> =
    listOf(
        MEDIA_STATUS_ACTIVE to "Active",
        MEDIA_STATUS_DEPRECATED to "Deprecated",
    )

internal fun toMediaSearchRowUi(model: DiscoveredApiModel): EnabledModelUi =
    EnabledModelUi(
        id = model.id,
        displayName = model.name?.takeIf { it.isNotBlank() } ?: model.id,
        lab = model.id.substringBefore('/').trim(),
        priceLabel = "",
        contextLabel = "",
        // Only tasks beyond the category chip ride the capability line, so
        // single-task rows keep the chip-only rendering they had before.
        capabilityLabel =
            model.tasks
                .filter { it != mediaChipTask(model.category, model.tasks) }
                .joinToString(" · ") { mediaTaskLabel(it) },
        isEnabled = false,
        categoryLabel = mediaCategoryLabel(model.category, model.tasks),
    )

internal fun mediaTaskLabel(task: MediaTask): String =
    MEDIA_CATEGORIES.firstOrNull { it.task == task }?.taskLabel ?: error("No media task label for $task")

/** The task whose label the category chip shows, or null when the chip comes from the category slug alone. */
private fun mediaChipTask(
    category: String?,
    tasks: Set<MediaTask>,
): MediaTask? {
    val normalized = category?.trim()?.lowercase(Locale.ROOT).orEmpty()
    if (normalized.isEmpty()) return tasks.firstOrNull()
    return MEDIA_CATEGORY_TASKS[normalized]
}

internal fun mediaCategoryLabel(
    category: String?,
    tasks: Set<MediaTask> = emptySet(),
): String {
    val normalized = category?.trim()?.lowercase(Locale.ROOT).orEmpty()
    if (normalized.isEmpty()) {
        return tasks.firstOrNull()?.let { task ->
            MEDIA_CATEGORIES.firstOrNull { it.task == task }?.chipLabel
        }.orEmpty()
    }
    return MEDIA_CATEGORIES.firstOrNull { it.slug == normalized }?.chipLabel
        ?: normalized
            .replace('-', ' ')
            .replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString() }
}

/**
 * Provided-media subsection rows (ENC-1158): live Fal catalog models.
 * Unseeded enables every catalog model, seeded membership is authoritative.
 */
internal fun buildMediaEnabledModelRows(
    catalog: List<DiscoveredApiModel>,
    state: ProvidedMediaEnabledModelsState,
    fallbackCatalogIds: Set<String> = catalog.mapTo(HashSet()) { it.id },
): List<SortableEnabledModelRow> {
    val effectiveIds = state.effectiveEnabledIds(fallbackCatalogIds)
    return catalog.map { model ->
        SortableEnabledModelRow(
            ui = toMediaSearchRowUi(model).copy(isEnabled = model.id in effectiveIds),
            priceSortKey = 0.0,
            contextSortKey = 0,
        )
    }
}

internal data class MediaEnabledUiBlock(
    val enabledCount: Int,
    val trendingModels: List<EnabledModelUi>,
    val enabledModels: List<EnabledModelUi>,
    val searchState: MediaSearchUiState,
)

internal fun buildMediaEnabledUiBlock(
    mediaSortableRows: List<SortableEnabledModelRow>,
    transient: EnabledModelsTransientState,
    mediaState: ProvidedMediaEnabledModelsState,
    mediaCatalogState: ProvidedMediaCatalogLoadState,
): MediaEnabledUiBlock {
    // Count scopes differ on purpose (ENC-1331): this enabledCount is
    // catalog-bounded so the headline enabled total never exceeds
    // totalCount, while the Media pinned header deliberately counts the
    // merged list below, which also retains enabled search-only rows.
    val enabledCount = mediaSortableRows.count { it.ui.isEnabled }
    val trendingModels = mediaSortableRows.map { it.ui }.withTrendingRanks()
    // One effective set serves both the search rows and the pinned merge:
    // catalog ids plus retained search ids (see buildMediaSearchUiState).
    val catalogIds = mediaCatalogState.loadedModels().mapTo(HashSet()) { it.id }
    val effectiveIds = mediaState.effectiveEnabledIds(catalogIds + transient.mediaSearch.results.map { it.id })
    val searchState = buildMediaSearchUiState(transient, effectiveIds)
    // Pinned rows merge retained search results regardless of search status, filtered by the live effective set.
    val enabledModels = mergeEnabledMediaRows(mediaSortableRows, searchState.results.filter { it.id in effectiveIds })
    return MediaEnabledUiBlock(
        enabledCount = enabledCount,
        trendingModels = trendingModels,
        enabledModels = enabledModels,
        searchState = searchState,
    )
}

internal fun ProvidedMediaCatalogLoadState.loadedModels(): List<DiscoveredApiModel> =
    (this as? ProvidedMediaCatalogLoadState.Loaded)?.models.orEmpty()

private fun mergeEnabledMediaRows(
    mediaSortableRows: List<SortableEnabledModelRow>,
    searchResults: List<EnabledModelUi>,
): List<EnabledModelUi> =
    (mediaSortableRows.filter { it.ui.isEnabled }.map { it.ui } + searchResults.filter { it.isEnabled })
        .distinctBy { it.id }

private fun buildMediaSearchUiState(
    transient: EnabledModelsTransientState,
    effectiveIds: Set<String>,
): MediaSearchUiState {
    // effectiveIds already includes search result IDs, so unseeded
    // non-trending rows match picker semantics and remain toggleable.
    val sortOption = transient.sortOption.clampedTo(EnabledModelsSourceTabUi.MEDIA)
    val mapped =
        transient.mediaSearch.results
            .map { row ->
                SortableEnabledModelRow(
                    ui = row.copy(isEnabled = row.id in effectiveIds),
                    priceSortKey = 0.0,
                    contextSortKey = 0,
                )
            }.sortedByEnabledModelsSort(sortOption)
            .map { it.ui }
    return MediaSearchUiState(
        query = transient.mediaSearch.query,
        category = transient.mediaSearch.category,
        statusFilter = transient.mediaSearch.statusFilter,
        status = transient.mediaSearch.status,
        results = mapped,
        message = transient.mediaSearch.message,
    )
}
