package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackActions
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackPromptUi
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackSlot
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.studio.components.PromptHeaderDivider

private const val PLACEHOLDER_ROW_KEY_PREFIX = "studio_placeholder_row_"
private const val GALLERY_ROW_CONTENT_TYPE = "gallery_row"
private const val GALLERY_PLACEHOLDER_ROW_CONTENT_TYPE = "gallery_placeholder_row"

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StudioGalleryPane(
    groupedGallery: List<StudioGalleryGroup>,
    selectedIds: Set<String>,
    isGenerating: Boolean,
    activeGenerationPrompt: String?,
    generationPlaceholderCount: Int,
    listState: LazyListState,
    topPadding: Dp,
    isImageGenerationConfigured: Boolean,
    onNavigateToSettings: () -> Unit,
    onMediaClick: (String) -> Unit,
    onMediaLongClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    optionalPackPrompt: InFeatureOptionalPackPromptUi? = null,
    optionalPackActions: InFeatureOptionalPackActions = InFeatureOptionalPackActions(),
) {
    Box(modifier = modifier) {
        if (groupedGallery.isEmpty() && !isGenerating) {
            if (!isImageGenerationConfigured) {
                UnconfiguredImageStudioState(
                    onNavigateToSettings = onNavigateToSettings,
                    topPadding = topPadding,
                )
            } else {
                EmptyStudioState(topPadding = topPadding)
            }
        } else {
            StudioGalleryList(
                groupedGallery = groupedGallery,
                selectedIds = selectedIds,
                isGenerating = isGenerating,
                activeGenerationPrompt = activeGenerationPrompt,
                generationPlaceholderCount = generationPlaceholderCount,
                listState = listState,
                topPadding = topPadding,
                onMediaClick = onMediaClick,
                onMediaLongClick = onMediaLongClick,
            )
        }
        InFeatureOptionalPackSlot(
            prompt = optionalPackPrompt,
            actions = optionalPackActions,
            topPadding = topPadding,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StudioGalleryList(
    groupedGallery: List<StudioGalleryGroup>,
    selectedIds: Set<String>,
    isGenerating: Boolean,
    activeGenerationPrompt: String?,
    generationPlaceholderCount: Int,
    listState: LazyListState,
    topPadding: Dp,
    onMediaClick: (String) -> Unit,
    onMediaLongClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val derived =
        rememberStudioGalleryListDerived(
            groupedGallery = groupedGallery,
            isGenerating = isGenerating,
            activeGenerationPrompt = activeGenerationPrompt,
            generationPlaceholderCount = generationPlaceholderCount,
            listState = listState,
            topPadding = topPadding,
        )

    LazyColumn(
        state = listState,
        modifier =
            modifier
                .fillMaxSize(),
        contentPadding =
            PaddingValues(
                top = topPadding,
                bottom = ShippopotamusSpacing.s4,
            ),
    ) {
        studioGalleryGroupsSection(
            derived = derived,
            groupedGallery = groupedGallery,
            selectedIds = selectedIds,
            onMediaClick = onMediaClick,
            onMediaLongClick = onMediaLongClick,
        )
        studioTrailingGenerationSectionIfNeeded(
            derived = derived,
            groupedGallery = groupedGallery,
            isGenerating = isGenerating,
            activeGenerationPrompt = activeGenerationPrompt,
            onMediaClick = onMediaClick,
            onMediaLongClick = onMediaLongClick,
        )
    }

    derived.stickyHeaderLayout.value?.let { headerLayout ->
        StudioStickyHeaderOverlay(
            headerLayout = headerLayout,
            expandedPromptHeaderKeys = derived.expandedPromptHeaderKeys,
            onExpandedChange = derived.onExpandedChange,
            onHeaderHeightChanged = derived.onHeaderHeightChanged,
        )
    }
}

private class StudioGalleryListDerived(
    val galleryRowsByGroup: List<Pair<List<StudioGalleryRow>, List<StudioGalleryRow>>>,
    val generationPlaceholderRows: List<List<Int>>,
    val stickyHeaderLayout: State<StudioStickyHeaderLayout?>,
    val expandedPromptHeaderKeys: List<String>,
    val onExpandedChange: (String, Boolean) -> Unit,
    val onHeaderHeightChanged: (Int) -> Unit,
)

@Composable
private fun rememberStudioGalleryListDerived(
    groupedGallery: List<StudioGalleryGroup>,
    isGenerating: Boolean,
    activeGenerationPrompt: String?,
    generationPlaceholderCount: Int,
    listState: LazyListState,
    topPadding: Dp,
): StudioGalleryListDerived {
    val promptHeaders =
        rememberStudioPromptHeaders(
            groupedGallery = groupedGallery,
            isGenerating = isGenerating,
            activeGenerationPrompt = activeGenerationPrompt,
            generationPlaceholderCount = generationPlaceholderCount,
        )
    // Single derivation per group, partitioned once into visible rows and
    // remaining placeholder rows; the LazyColumn body consumes these pairs
    // instead of rebuilding the same rows inside the DSL.
    val galleryRowsByGroup =
        rememberStudioGalleryRowsByGroup(
            groupedGallery = groupedGallery,
            isGenerating = isGenerating,
            activeGenerationPrompt = activeGenerationPrompt,
            generationPlaceholderCount = generationPlaceholderCount,
        )
    val generationPlaceholderRows = rememberStudioGenerationPlaceholderRows(generationPlaceholderCount)
    val stickyHeaderHeightState = remember { mutableIntStateOf(0) }
    var stickyHeaderHeightPx by stickyHeaderHeightState
    var expandedPromptHeaderKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(promptHeaders) {
        val activeHeaderKeys = promptHeaders.map { header -> header.key }
        expandedPromptHeaderKeys = expandedPromptHeaderKeys.filter { key -> key in activeHeaderKeys }
    }
    val stickyTopPx = with(LocalDensity.current) { topPadding.roundToPx() }
    val stickyHeaderLayout =
        rememberStudioStickyHeaderLayout(
            promptHeaders = promptHeaders,
            listState = listState,
            stickyTopPx = stickyTopPx,
            headerHeightPxState = stickyHeaderHeightState,
        )
    val onExpandedChange: (String, Boolean) -> Unit = { headerKey, isExpanded ->
        expandedPromptHeaderKeys =
            updateStudioExpandedHeaderKeys(
                expandedHeaderKeys = expandedPromptHeaderKeys,
                headerKey = headerKey,
                isExpanded = isExpanded,
            )
    }
    return StudioGalleryListDerived(
        galleryRowsByGroup = galleryRowsByGroup,
        generationPlaceholderRows = generationPlaceholderRows,
        stickyHeaderLayout = stickyHeaderLayout,
        expandedPromptHeaderKeys = expandedPromptHeaderKeys,
        onExpandedChange = onExpandedChange,
        onHeaderHeightChanged = { stickyHeaderHeightPx = it },
    )
}

@OptIn(ExperimentalFoundationApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.studioGalleryGroupsSection(
    derived: StudioGalleryListDerived,
    groupedGallery: List<StudioGalleryGroup>,
    selectedIds: Set<String>,
    onMediaClick: (String) -> Unit,
    onMediaLongClick: (String) -> Unit,
) {
    groupedGallery.zip(derived.galleryRowsByGroup).forEachIndexed { index, (group, rowsPartition) ->
        val (visibleRows, remainingPlaceholderRows) = rowsPartition
        studioGroupSection(
            index = index,
            groupPrompt = group.prompt,
            visibleRows = visibleRows,
            remainingPlaceholderRows = remainingPlaceholderRows,
            expandedPromptHeaderKeys = derived.expandedPromptHeaderKeys,
            stickyHeaderLayout = derived.stickyHeaderLayout,
            selectedIds = selectedIds,
            onMediaClick = onMediaClick,
            onMediaLongClick = onMediaLongClick,
            onExpandedChange = derived.onExpandedChange,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.studioTrailingGenerationSectionIfNeeded(
    derived: StudioGalleryListDerived,
    groupedGallery: List<StudioGalleryGroup>,
    isGenerating: Boolean,
    activeGenerationPrompt: String?,
    onMediaClick: (String) -> Unit,
    onMediaLongClick: (String) -> Unit,
) {
    if (
        isGenerating &&
            activeGenerationPrompt != null &&
            shouldShowStudioTrailingGenerationSection(groupedGallery, isGenerating, activeGenerationPrompt)
    ) {
        studioTrailingGenerationSection(
            groupedGallery = groupedGallery,
            activeGenerationPrompt = activeGenerationPrompt,
            generationPlaceholderRows = derived.generationPlaceholderRows,
            expandedPromptHeaderKeys = derived.expandedPromptHeaderKeys,
            stickyHeaderLayout = derived.stickyHeaderLayout,
            onExpandedChange = derived.onExpandedChange,
            onMediaClick = onMediaClick,
            onMediaLongClick = onMediaLongClick,
        )
    }
}

@Composable
private fun rememberStudioPromptHeaders(
    groupedGallery: List<StudioGalleryGroup>,
    isGenerating: Boolean,
    activeGenerationPrompt: String?,
    generationPlaceholderCount: Int,
): List<StudioPromptHeaderInfo> =
    remember(
        groupedGallery,
        isGenerating,
        activeGenerationPrompt,
        generationPlaceholderCount,
    ) {
        buildStudioPromptHeaderInfo(
            groupedGallery = groupedGallery,
            isGenerating = isGenerating,
            activeGenerationPrompt = activeGenerationPrompt,
            generationPlaceholderCount = generationPlaceholderCount,
        )
    }

@Composable
private fun rememberStudioGalleryRowsByGroup(
    groupedGallery: List<StudioGalleryGroup>,
    isGenerating: Boolean,
    activeGenerationPrompt: String?,
    generationPlaceholderCount: Int,
): List<Pair<List<StudioGalleryRow>, List<StudioGalleryRow>>> =
    remember(
        groupedGallery,
        isGenerating,
        activeGenerationPrompt,
        generationPlaceholderCount,
    ) {
        groupedGallery.map { group ->
            val isActiveGenerationGroup =
                isStudioActiveGenerationGroup(
                    groupPrompt = group.prompt,
                    isGenerating = isGenerating,
                    activeGenerationPrompt = activeGenerationPrompt,
                )
            buildStudioGalleryRows(
                group = group,
                placeholderCount = if (isActiveGenerationGroup) generationPlaceholderCount else 0,
            ).partition { it.mediaItems.isNotEmpty() }
        }
    }

@Composable
private fun rememberStudioGenerationPlaceholderRows(generationPlaceholderCount: Int): List<List<Int>> =
    remember(generationPlaceholderCount) {
        (0 until generationPlaceholderCount).chunked(GRID_COLUMNS)
    }

@Composable
private fun rememberStudioStickyHeaderLayout(
    promptHeaders: List<StudioPromptHeaderInfo>,
    listState: LazyListState,
    stickyTopPx: Int,
    headerHeightPxState: State<Int>,
): State<StudioStickyHeaderLayout?> =
    remember(promptHeaders, listState, stickyTopPx) {
        derivedStateOf {
            calculateStudioStickyHeaderLayout(
                headers = promptHeaders,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                visibleItems =
                    listState.layoutInfo.visibleItemsInfo.map { visibleItem ->
                        StudioVisibleListItemInfo(
                            key = visibleItem.key,
                            offset = visibleItem.offset,
                        )
                    },
                stickyTopPx = stickyTopPx,
                headerHeightPx = headerHeightPxState.value,
            )
        }
    }

@Composable
private fun StudioPromptHeaderItem(
    headerKey: String,
    prompt: String,
    isExpanded: Boolean,
    showSectionDivider: Boolean,
    stickyHeaderLayout: State<StudioStickyHeaderLayout?>,
    omitTopBorder: Boolean = false,
    onExpandedChange: (String, Boolean) -> Unit,
) {
    PromptHeaderDivider(
        prompt = prompt,
        isExpanded = isExpanded,
        onExpandedChange = { isExpanded -> onExpandedChange(headerKey, isExpanded) },
        omitTopBorder = omitTopBorder,
        showSectionDivider = showSectionDivider,
        modifier =
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = if (stickyHeaderLayout.value?.key == headerKey) 0f else 1f
                },
    )
}

private fun androidx.compose.foundation.lazy.LazyListScope.studioGroupSection(
    index: Int,
    groupPrompt: String,
    visibleRows: List<StudioGalleryRow>,
    remainingPlaceholderRows: List<StudioGalleryRow>,
    expandedPromptHeaderKeys: List<String>,
    stickyHeaderLayout: State<StudioStickyHeaderLayout?>,
    selectedIds: Set<String>,
    onMediaClick: (String) -> Unit,
    onMediaLongClick: (String) -> Unit,
    onExpandedChange: (String, Boolean) -> Unit,
) {
    val headerKey = studioPromptHeaderKey(groupIndex = index, prompt = groupPrompt)
    item(key = headerKey) {
        StudioPromptHeaderItem(
            headerKey = headerKey,
            prompt = groupPrompt,
            isExpanded = headerKey in expandedPromptHeaderKeys,
            showSectionDivider = index > 0,
            stickyHeaderLayout = stickyHeaderLayout,
            onExpandedChange = onExpandedChange,
        )
    }

    studioVisibleRows(visibleRows, selectedIds, onMediaClick, onMediaLongClick)

    if (remainingPlaceholderRows.isNotEmpty()) {
        studioPlaceholderRows(remainingPlaceholderRows, index, onMediaClick, onMediaLongClick)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.studioVisibleRows(
    visibleRows: List<StudioGalleryRow>,
    selectedIds: Set<String>,
    onMediaClick: (String) -> Unit,
    onMediaLongClick: (String) -> Unit,
) {
    items(
        items = visibleRows,
        key = { row -> studioGalleryRowKey(row.mediaItems) },
        contentType = { GALLERY_ROW_CONTENT_TYPE },
    ) { row ->
        GalleryGridRow(
            rowItems = row.mediaItems,
            selectedIds = selectedIds,
            placeholderCount = row.placeholderCount,
            onMediaClick = onMediaClick,
            onMediaLongClick = onMediaLongClick,
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.studioPlaceholderRows(
    remainingPlaceholderRows: List<StudioGalleryRow>,
    groupIndex: Int,
    onMediaClick: (String) -> Unit,
    onMediaLongClick: (String) -> Unit,
) {
    itemsIndexed(
        items = remainingPlaceholderRows,
        key = { rowIndex, _ -> "$PLACEHOLDER_ROW_KEY_PREFIX${groupIndex}_$rowIndex" },
        contentType = { _, _ -> GALLERY_PLACEHOLDER_ROW_CONTENT_TYPE },
    ) { _, row ->
        GalleryGridRow(
            rowItems = emptyList(),
            selectedIds = emptySet(),
            placeholderCount = row.placeholderCount,
            onMediaClick = onMediaClick,
            onMediaLongClick = onMediaLongClick,
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.studioTrailingGenerationSection(
    groupedGallery: List<StudioGalleryGroup>,
    activeGenerationPrompt: String,
    generationPlaceholderRows: List<List<Int>>,
    expandedPromptHeaderKeys: List<String>,
    stickyHeaderLayout: State<StudioStickyHeaderLayout?>,
    onExpandedChange: (String, Boolean) -> Unit,
    onMediaClick: (String) -> Unit,
    onMediaLongClick: (String) -> Unit,
) {
    val headerKey =
        studioPromptHeaderKey(
            groupIndex = groupedGallery.size,
            prompt = activeGenerationPrompt,
        )
    item(key = headerKey) {
        StudioPromptHeaderItem(
            headerKey = headerKey,
            prompt = activeGenerationPrompt,
            isExpanded = headerKey in expandedPromptHeaderKeys,
            showSectionDivider = groupedGallery.isNotEmpty(),
            stickyHeaderLayout = stickyHeaderLayout,
            onExpandedChange = onExpandedChange,
        )
    }
    items(
        items = generationPlaceholderRows,
        key = { row -> "$PLACEHOLDER_ROW_KEY_PREFIX${row.first()}" },
        contentType = { GALLERY_PLACEHOLDER_ROW_CONTENT_TYPE },
    ) { row ->
        GalleryGridRow(
            rowItems = emptyList(),
            selectedIds = emptySet(),
            placeholderCount = row.size,
            onMediaClick = onMediaClick,
            onMediaLongClick = onMediaLongClick,
        )
    }
}

@Composable
private fun StudioStickyHeaderOverlay(
    headerLayout: StudioStickyHeaderLayout,
    expandedPromptHeaderKeys: List<String>,
    onExpandedChange: (String, Boolean) -> Unit,
    onHeaderHeightChanged: (Int) -> Unit,
) {
    PromptHeaderDivider(
        prompt = headerLayout.prompt,
        isExpanded = headerLayout.key in expandedPromptHeaderKeys,
        onExpandedChange = { isExpanded -> onExpandedChange(headerLayout.key, isExpanded) },
        omitTopBorder = true,
        modifier =
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(x = 0, y = headerLayout.yOffset) }
                .onSizeChanged { size -> onHeaderHeightChanged(size.height) },
    )
}
