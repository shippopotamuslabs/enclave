// ENC-943 (TooManyFunctions, 11 functions): Enabled Models UI mappers surface; grouping rejected: extracting would scatter this cohesive mapper surface across files callers must reach through.
@file:Suppress("TooManyFunctions")

package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.EnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.ModelType
import java.util.Locale

internal fun formatPriceLabel(
    promptUsdPerMillion: Double,
    completionUsdPerMillion: Double,
): String {
    if (promptUsdPerMillion <= 0 && completionUsdPerMillion <= 0) return ""
    val prompt = String.format(Locale.US, "%.2f", promptUsdPerMillion)
    val completion = String.format(Locale.US, "%.2f", completionUsdPerMillion)
    return "$$prompt in / $$completion out per 1M tokens"
}

internal fun formatContextLabel(contextLength: Int): String {
    if (contextLength <= 0) return ""
    val grouped = String.format(Locale.US, "%,d", contextLength)
    return "$grouped context"
}

/** "Last fetched" line for the Enabled Models header (ENC-1075); Locale.US like the other labels here. */
internal fun formatEnabledModelsLastFetched(
    builtAtMillis: Long,
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
): String {
    val dateTime = java.time.Instant.ofEpochMilli(builtAtMillis).atZone(zone)
    val formatted =
        java.time.format.DateTimeFormatter
            .ofPattern("MMM dd, yyyy, h:mm a", java.util.Locale.US)
            .format(dateTime)
    return "Last fetched $formatted"
}

/**
 * Sorted slot display labels for one model (ENC-644): the single formatter
 * behind both the row's assigned-slot line and the toggle blocked message,
 * so both surfaces list slots in the same order.
 */
internal fun sortedAssignedSlotLabels(slots: Collection<ModelType>): List<String> =
    slots.map { it.displayLabel }.sorted()

internal fun capabilityLabelFor(
    isMultimodal: Boolean,
    supportsReasoning: Boolean,
): String =
    listOfNotNull(
        "Vision".takeIf { isMultimodal },
        "Reasoning".takeIf { supportsReasoning },
    ).joinToString(" · ")

/**
 * One OpenRouter BYOK configuration offered in the BYOK subsection (ENC-1045).
 * Price/context sort keys come from the saved configuration pricing and
 * context window; zero means unknown (sorts as cheapest/smallest).
 */
internal data class ByokEnabledModelCatalogEntry(
    val configId: String,
    val displayName: String,
    val modelId: String,
    val isMultimodal: Boolean,
    val promptUsdPerMillion: Double = 0.0,
    val completionUsdPerMillion: Double = 0.0,
    val contextLength: Int = 0,
)

/**
 * One local configuration offered in the Local subsection (ENC-1045).
 * Local rows carry no price; [contextLength] is the configuration context
 * window and drives the context sort.
 */
internal data class LocalEnabledModelCatalogEntry(
    val configId: String,
    val displayName: String,
    val assetDisplayName: String,
    val contextLength: Int = 0,
)

// ENC-943 (LongParameterList, 10 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
/**
 * Builds the Enabled Models section state from the catalog, the persisted
 * allowlist, and the transient search/filter/sort state (ENC-644).
 *
 * The allowlist follows [EnabledModelsState] rules: an unseeded store falls
 * back to the roster default-enabled set (`defaultEnabledIds`), a seeded
 * store is authoritative even when empty.
 * Search matches name, id, and lab. Lab values come from the model id prefix.
 * The headline [EnabledModelsUiState.enabledCount] /
 * [EnabledModelsUiState.totalCount] span Provided, BYOK, Local, and Media
 * rows (unfiltered), so the headline moves with every subsection toggle;
 * per-subsection counts stay separate.
 */
internal fun buildEnabledModelsUiState(
    enabledState: EnabledModelsState,
    transient: EnabledModelsTransientState,
    defaultModels: List<DefaultModelAssignment>,
    catalog: List<ProvidedRosterModel>,
    defaultEnabledIds: Set<String> = emptySet(),
    byokState: ByokEnabledModelsState = ByokEnabledModelsState(),
    byokCatalog: List<ByokEnabledModelCatalogEntry> = emptyList(),
    localState: LocalEnabledModelsState = LocalEnabledModelsState(),
    localCatalog: List<LocalEnabledModelCatalogEntry> = emptyList(),
    catalogState: ProvidedCatalogLoadState = ProvidedCatalogLoadState.Loaded(catalog),
    accountPresence: AccountPresenceUi = AccountPresenceUi.NO_ACCOUNT,
    mediaState: ProvidedMediaEnabledModelsState = ProvidedMediaEnabledModelsState(),
    mediaCatalogState: ProvidedMediaCatalogLoadState = ProvidedMediaCatalogLoadState.Loading,
): EnabledModelsUiState {
    val rows = providedSortableRows(catalog, enabledState, defaultEnabledIds, defaultModels)
    val query = transient.searchQuery.trim().lowercase(Locale.US)
    // The lab filter stays Provided-scoped: labs are the OpenRouter vendor
    // prefixes of Provided model ids, while BYOK rows carry their model id
    // and Local rows carry their asset name in the same field. Filtering
    // those subsections by a Provided lab would hide rows the user can
    // still search for by name/id. The available-only filter is
    // Provided-scoped the same way (ENC-1075): usable-provider state comes
    // from the live catalog endpoints, which only Provided rows carry, so
    // BYOK/Local rows stay visible under it. Search and sort apply to all
    // three subsections (ENC-1045 R1). Enabled-only (ENC-1159) differs:
    // every subsection carries an enabled flag, so it filters all three.
    // Effective labs (ENC-1075): null transient means all providers;
    // a non-null set intersects the current roster, pruning stale labs.
    // An explicit empty set hides every Provided row.
    val labs = rows.map { it.ui.lab }.distinct().sorted()
    val effectiveLabs = transient.selectedLabs?.intersect(labs.toSet()) ?: labs.toSet()
    val labAndAvailableRows =
        rows.filter { row ->
            row.ui.lab in effectiveLabs && (!transient.availableOnly || row.hasUsableProvider)
        }
    val byokSortableRows = buildByokEnabledModelRows(byokCatalog, byokState, defaultModels)
    val localSortableRows = buildLocalEnabledModelRows(localCatalog, localState, defaultModels)
    val mediaSortableRows = buildMediaEnabledModelRows(mediaCatalogState.loadedModels(), mediaState)
    val byokEnabledCount = byokSortableRows.count { it.ui.isEnabled }
    val localEnabledCount = localSortableRows.count { it.ui.isEnabled }
    val mediaBlock = buildMediaEnabledUiBlock(mediaSortableRows, transient, mediaState, mediaCatalogState)
    return EnabledModelsUiState(
        accountPresence = accountPresence,
        sourceTab = transient.sourceTab,
        catalogStatus = providedCatalogStatusUi(catalogState),
        builtAtMillis = (catalogState as? ProvidedCatalogLoadState.Loaded)?.builtAtMillis,
        searchQuery = transient.searchQuery,
        selectedLabs = effectiveLabs,
        labs = labs,
        availableOnly = transient.availableOnly,
        enabledOnly = transient.enabledOnly,
        sortOption = transient.sortOption,
        blockedMessage = transient.blockedMessage,
        cloud = cloudSection(rows, labAndAvailableRows, catalogState, transient, query),
        byok = sourceSection(byokSortableRows, transient, query, byokEnabledCount),
        local = sourceSection(localSortableRows, transient, query, localEnabledCount),
        media = mediaSection(mediaBlock, mediaSortableRows, transient, query, mediaCatalogState),
    )
}

private fun cloudSection(
    rows: List<SortableEnabledModelRow>,
    labAndAvailableRows: List<SortableEnabledModelRow>,
    catalogState: ProvidedCatalogLoadState,
    transient: EnabledModelsTransientState,
    query: String,
): EnabledModelsSectionRowsUi =
    EnabledModelsSectionRowsUi(
        enabledModels =
            rows.filter { it.ui.isEnabled }.sortedBy { it.ui.displayName.lowercase(Locale.US) }.map { it.ui },
        trendingModels = buildCloudTrendingModels(rows, catalogState),
        models = filteredSubsectionModels(labAndAvailableRows, transient, query),
        enabledCount = rows.count { it.ui.isEnabled },
        totalCount = rows.size,
    )

/** BYOK and Local sections share this one builder; only the caller's rows differ. */
private fun sourceSection(
    rows: List<SortableEnabledModelRow>,
    transient: EnabledModelsTransientState,
    query: String,
    enabledCount: Int,
): EnabledModelsSectionRowsUi =
    EnabledModelsSectionRowsUi(
        enabledModels = rows.filter { it.ui.isEnabled }.map { it.ui },
        models = filteredSubsectionModels(rows, transient, query),
        enabledCount = enabledCount,
        totalCount = rows.size,
    )

private fun mediaSection(
    mediaBlock: MediaEnabledUiBlock,
    rows: List<SortableEnabledModelRow>,
    transient: EnabledModelsTransientState,
    query: String,
    catalogState: ProvidedMediaCatalogLoadState,
): MediaSectionUi =
    MediaSectionUi(
        rows =
            EnabledModelsSectionRowsUi(
                enabledModels = mediaBlock.enabledModels,
                trendingModels = mediaBlock.trendingModels,
                models = filteredSubsectionModels(rows, transient, query),
                enabledCount = mediaBlock.enabledCount,
                totalCount = rows.size,
            ),
        catalogStatus = mediaCatalogStatusUi(catalogState),
        search = mediaBlock.searchState,
    )

private data class MediaEnabledUiBlock(
    val enabledCount: Int,
    val trendingModels: List<EnabledModelUi>,
    val enabledModels: List<EnabledModelUi>,
    val searchState: MediaSearchUiState,
)

private fun buildMediaEnabledUiBlock(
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
    return MediaEnabledUiBlock(enabledCount, trendingModels, enabledModels, searchState)
}

private fun ProvidedMediaCatalogLoadState.loadedModels(): List<DiscoveredApiModel> =
    (this as? ProvidedMediaCatalogLoadState.Loaded)?.models.orEmpty()

private fun mergeEnabledMediaRows(
    mediaSortableRows: List<SortableEnabledModelRow>,
    searchResults: List<EnabledModelUi>,
): List<EnabledModelUi> =
    (mediaSortableRows.filter { it.ui.isEnabled }.map { it.ui } + searchResults.filter { it.isEnabled })
        .distinctBy { it.id }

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

private fun buildCloudTrendingModels(
    rows: List<SortableEnabledModelRow>,
    catalogState: ProvidedCatalogLoadState,
): List<EnabledModelUi> {
    val trendingIds = (catalogState as? ProvidedCatalogLoadState.Loaded)?.trendingModelIds.orEmpty()
    val rowsById = rows.associateBy { it.ui.id }
    return trendingIds.mapNotNull { rowsById[it]?.ui }.withTrendingRanks()
}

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

private fun providedCatalogStatusUi(state: ProvidedCatalogLoadState): EnabledModelsCatalogStatusUi =
    when (state) {
        ProvidedCatalogLoadState.Loading -> EnabledModelsCatalogStatusUi.LOADING
        ProvidedCatalogLoadState.SignedOut -> EnabledModelsCatalogStatusUi.SIGNED_OUT
        is ProvidedCatalogLoadState.Loaded -> EnabledModelsCatalogStatusUi.LOADED
        is ProvidedCatalogLoadState.Failed -> EnabledModelsCatalogStatusUi.FAILED
    }

private fun filteredSubsectionModels(
    rows: List<SortableEnabledModelRow>,
    transient: EnabledModelsTransientState,
    query: String,
): List<EnabledModelUi> =
    rows
        .enabledOnlyFiltered(transient.enabledOnly)
        .filter { rowMatchesQuery(it.ui, query) }
        .sortedByEnabledModelsSort(transient.sortOption)
        .map { it.ui }

private fun mediaCatalogStatusUi(state: ProvidedMediaCatalogLoadState): EnabledModelsCatalogStatusUi =
    when (state) {
        ProvidedMediaCatalogLoadState.Loading -> EnabledModelsCatalogStatusUi.LOADING
        is ProvidedMediaCatalogLoadState.Loaded -> EnabledModelsCatalogStatusUi.LOADED
        ProvidedMediaCatalogLoadState.Failed -> EnabledModelsCatalogStatusUi.FAILED
    }

private const val MAX_TRENDING_ROWS = 10

/** First [MAX_TRENDING_ROWS] rows stamped with 1-based trending ranks. */
private fun List<EnabledModelUi>.withTrendingRanks(): List<EnabledModelUi> =
    take(MAX_TRENDING_ROWS).mapIndexed { index, row -> row.copy(trendingRank = index + 1) }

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
private fun buildMediaEnabledModelRows(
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

/**
 * Provided catalog rows before search/filter/sort (ENC-644). Unseeded stores
 * fall back to the roster default-enabled set; seeded stores stay
 * authoritative (ENC-1042).
 */
private fun providedSortableRows(
    catalog: List<ProvidedRosterModel>,
    enabledState: EnabledModelsState,
    defaultEnabledIds: Set<String>,
    defaultModels: List<DefaultModelAssignment>,
): List<SortableEnabledModelRow> {
    val effectiveIds = enabledState.effectiveEnabledIds(defaultEnabledIds)
    return catalog.map { model ->
        SortableEnabledModelRow(
            ui =
                EnabledModelUi(
                    id = model.modelId,
                    displayName = model.displayName,
                    // Lab: vendor prefix of the model id (`vendor/model`).
                    lab = model.modelId.substringBefore('/').trim(),
                    priceLabel = formatPriceLabel(model.promptUsdPerMillion, model.completionUsdPerMillion),
                    contextLabel = formatContextLabel(model.contextLength),
                    capabilityLabel = capabilityLabelFor(model.isMultimodal, model.supportsReasoning),
                    isEnabled = model.modelId in effectiveIds,
                    allProvidersDown = model.allProvidersDown,
                    requiresDataCollection = model.requiresDataCollection,
                    assignedSlotLabels =
                        sortedAssignedSlotLabels(
                            EnabledModelsPolicy.activeProvidedSlotsForModel(
                                modelId = model.modelId,
                                assignments = defaultModels,
                            ),
                        ),
                ),
            priceSortKey = model.promptUsdPerMillion + model.completionUsdPerMillion,
            contextSortKey = model.contextLength,
            // Usable only with at least one endpoint and not every endpoint
            // down (ENC-1075); the parser leaves allProvidersDown false for
            // a zero-endpoint model, so both halves must be checked.
            hasUsableProvider = model.endpoints.isNotEmpty() && !model.allProvidersDown,
        )
    }
}

/**
 * BYOK subsection rows (ENC-1045): unseeded enables every visible config,
 * seeded membership is authoritative (no starter curation).
 */
private fun buildByokEnabledModelRows(
    catalog: List<ByokEnabledModelCatalogEntry>,
    state: ByokEnabledModelsState,
    defaultModels: List<DefaultModelAssignment>,
): List<SortableEnabledModelRow> {
    val effectiveIds = state.effectiveEnabledIds(catalog.map { it.configId }.toSet())
    return catalog.map { entry ->
        SortableEnabledModelRow(
            ui =
                EnabledModelUi(
                    id = entry.configId,
                    displayName = entry.displayName,
                    lab = entry.modelId,
                    priceLabel = formatPriceLabel(entry.promptUsdPerMillion, entry.completionUsdPerMillion),
                    contextLabel = formatContextLabel(entry.contextLength),
                    capabilityLabel = if (entry.isMultimodal) "Vision" else "",
                    isEnabled = entry.configId in effectiveIds,
                    assignedSlotLabels =
                        sortedAssignedSlotLabels(
                            ByokEnabledModelsPolicy.activeApiSlotsForModel(entry.configId, defaultModels),
                        ),
                ),
            priceSortKey = entry.promptUsdPerMillion + entry.completionUsdPerMillion,
            contextSortKey = entry.contextLength,
        )
    }
}

/**
 * Local subsection rows (ENC-1045): same seeded/unseeded rules as
 * [buildByokEnabledModelRows].
 */
private fun buildLocalEnabledModelRows(
    catalog: List<LocalEnabledModelCatalogEntry>,
    state: LocalEnabledModelsState,
    defaultModels: List<DefaultModelAssignment>,
): List<SortableEnabledModelRow> {
    val effectiveIds = state.effectiveEnabledIds(catalog.map { it.configId }.toSet())
    return catalog.map { entry ->
        SortableEnabledModelRow(
            ui =
                EnabledModelUi(
                    id = entry.configId,
                    displayName = entry.displayName,
                    lab = entry.assetDisplayName,
                    priceLabel = "",
                    contextLabel = formatContextLabel(entry.contextLength),
                    capabilityLabel = "",
                    isEnabled = entry.configId in effectiveIds,
                    assignedSlotLabels =
                        sortedAssignedSlotLabels(
                            LocalEnabledModelsPolicy.activeLocalSlotsForModel(entry.configId, defaultModels),
                        ),
                ),
            // Local rows carry no price, so the price sort key is a tie for
            // every row and the stable sort keeps catalog order.
            priceSortKey = 0.0,
            contextSortKey = entry.contextLength,
        )
    }
}

/**
 * Search predicate shared by all three subsections (ENC-1045 R1): matches
 * the text a row displays — its display name, its id (config id for
 * BYOK/Local, model id for Provided), and its lab/detail line.
 */
private fun rowMatchesQuery(
    row: EnabledModelUi,
    query: String,
): Boolean =
    query.isEmpty() ||
        row.displayName.lowercase(Locale.US).contains(query) ||
        row.id.lowercase(Locale.US).contains(query) ||
        row.lab.lowercase(Locale.US).contains(query)

/** Enabled-only filter shared by all three subsections (ENC-1159); off keeps every row. */
private fun List<SortableEnabledModelRow>.enabledOnlyFiltered(enabledOnly: Boolean): List<SortableEnabledModelRow> =
    if (enabledOnly) filter { it.ui.isEnabled } else this

/** Applies the transient sort option to any row type via shared field comparators. */
internal fun <T> List<T>.sortedByEnabledModelsOption(
    option: EnabledModelsSortOptionUi,
    displayName: (T) -> String,
    price: (T) -> Double,
    context: (T) -> Int,
    category: (T) -> String,
): List<T> {
    val comparator: Comparator<T> =
        when (option.sort) {
            EnabledModelsSortUi.NAME -> compareBy { displayName(it).lowercase(Locale.US) }
            EnabledModelsSortUi.PRICE -> compareBy { price(it) }
            EnabledModelsSortUi.CONTEXT -> compareBy { context(it) }
            EnabledModelsSortUi.CATEGORY ->
                compareBy<T> { category(it).lowercase(Locale.US) }
                    .thenBy { displayName(it).lowercase(Locale.US) }
        }
    return if (option.direction == EnabledModelsSortDirectionUi.ASCENDING) {
        sortedWith(comparator)
    } else {
        sortedWith(comparator.reversed())
    }
}

/** Applies the transient sort option to any subsection's rows (ENC-1045 R1, ENC-1075). */
private fun List<SortableEnabledModelRow>.sortedByEnabledModelsSort(option: EnabledModelsSortOptionUi): List<SortableEnabledModelRow> =
    sortedByEnabledModelsOption(
        option = option,
        displayName = { it.ui.displayName },
        price = { it.priceSortKey },
        context = { it.contextSortKey },
        category = { it.ui.categoryLabel },
    )

private data class SortableEnabledModelRow(
    val ui: EnabledModelUi,
    val priceSortKey: Double,
    val contextSortKey: Int,
    /** Provided: has a usable endpoint; BYOK/Local rows always carry true (ENC-1075). */
    val hasUsableProvider: Boolean = true,
)
