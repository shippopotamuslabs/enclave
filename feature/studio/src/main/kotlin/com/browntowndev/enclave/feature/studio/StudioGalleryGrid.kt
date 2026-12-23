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
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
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
                studioGalleryListArgs = StudioGalleryListArgs(
                    groupedGallery = groupedGallery,
                    selectedIds = selectedIds,
                    isGenerating = isGenerating,
                    activeGenerationPrompt = activeGenerationPrompt,
                    generationPlaceholderCount = generationPlaceholderCount,
                    listState = listState,
                    topPadding = topPadding,
                    onMediaClick = onMediaClick,
                    onMediaLongClick = onMediaLongClick,
                ),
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

internal data class StudioGalleryListArgs(
    val groupedGallery: List<StudioGalleryGroup>,
    val selectedIds: Set<String>,
    val isGenerating: Boolean,
    val activeGenerationPrompt: String?,
    val generationPlaceholderCount: Int,
    val listState: LazyListState,
    val topPadding: Dp,
    val onMediaClick: (String) -> Unit,
    val onMediaLongClick: (String) -> Unit,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StudioGalleryList(
    studioGalleryListArgs: StudioGalleryListArgs,
    modifier: Modifier = Modifier,
) {
    val promptHeaders =
        rememberStudioPromptHeaders(studioGalleryListArgs
            
            
            .groupedGallery, studioGalleryListArgs
            
            
            
            .isGenerating, studioGalleryListArgs
            .activeGenerationPrompt, studioGalleryListArgs.generationPlaceholderCount)
    val galleryRowsByGroup =
        rememberStudioGalleryRowsByGroup(studioGalleryListArgs.groupedGallery, studioGalleryListArgs.isGenerating, studioGalleryListArgs
            .activeGenerationPrompt, studioGalleryListArgs.generationPlaceholderCount)
    val generationPlaceholderRows = rememberStudioGenerationPlaceholderRows(studioGalleryListArgs.generationPlaceholderCount)
    val stickyHeaderHeightState = remember { mutableIntStateOf(0) }
    val expandedPromptHeaderKeysState = rememberSaveable { mutableStateOf(emptyList<String>()) }
    val derived = rememberStudioGalleryListDerived(
        rememberStudioGalleryListDerivedArgs = RememberStudioGalleryListDerivedArgs(
            promptHeaders = promptHeaders,
            galleryRowsByGroup = galleryRowsByGroup,
            generationPlaceholderRows = generationPlaceholderRows,
            stickyHeaderHeightState = stickyHeaderHeightState,
            expandedPromptHeaderKeysState = expandedPromptHeaderKeysState,
            listState = studioGalleryListArgs.listState,
            topPadding = studioGalleryListArgs.topPadding,
        ),
    )

    LazyColumn(
        state = studioGalleryListArgs.listState,
        modifier =
            modifier
                .fillMaxSize(),
        contentPadding =
            PaddingValues(
                top = studioGalleryListArgs.topPadding,
                bottom = ShippopotamusSpacing.s4,
            ),
    ) {
        studioGalleryGroupsSection(
            derived = derived,
            groupedGallery = studioGalleryListArgs.groupedGallery,
            selectedIds = studioGalleryListArgs.selectedIds,
            onMediaClick = studioGalleryListArgs.onMediaClick,
            onMediaLongClick = studioGalleryListArgs.onMediaLongClick,
        )
        studioTrailingGenerationSectionIfNeeded(
            studioTrailingGenerationSectionIfNeededArgs = StudioTrailingGenerationSectionIfNeededArgs(
                derived = derived,
                groupedGallery = studioGalleryListArgs.groupedGallery,
                isGenerating = studioGalleryListArgs.isGenerating,
                activeGenerationPrompt = studioGalleryListArgs.activeGenerationPrompt,
                onMediaClick = studioGalleryListArgs.onMediaClick,
                onMediaLongClick = studioGalleryListArgs.onMediaLongClick,
            ),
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

private data class RememberStudioGalleryListDerivedArgs(
    val promptHeaders: List<StudioPromptHeaderInfo>,
    val galleryRowsByGroup: List<Pair<List<StudioGalleryRow>, List<StudioGalleryRow>>>,
    val generationPlaceholderRows: List<List<Int>>,
    val stickyHeaderHeightState: MutableIntState,
    val expandedPromptHeaderKeysState: MutableState<List<String>>,
    val listState: LazyListState,
    val topPadding: Dp,
)

@Composable
private fun rememberStudioGalleryListDerived(
    rememberStudioGalleryListDerivedArgs: RememberStudioGalleryListDerivedArgs,
): StudioGalleryListDerived {
    var stickyHeaderHeightPx by rememberStudioGalleryListDerivedArgs.stickyHeaderHeightState
    var expandedPromptHeaderKeys by rememberStudioGalleryListDerivedArgs.expandedPromptHeaderKeysState
    LaunchedEffect(rememberStudioGalleryListDerivedArgs.promptHeaders) {
        val activeHeaderKeys = rememberStudioGalleryListDerivedArgs.promptHeaders.map { header -> header.key }
        expandedPromptHeaderKeys = expandedPromptHeaderKeys.filter { key -> key in activeHeaderKeys }
    }
    val stickyTopPx = with(LocalDensity.current) { rememberStudioGalleryListDerivedArgs.topPadding.roundToPx() }
    val stickyHeaderLayout =
        rememberStudioStickyHeaderLayout(
            promptHeaders = rememberStudioGalleryListDerivedArgs.promptHeaders,
            listState = rememberStudioGalleryListDerivedArgs.listState,
            stickyTopPx = stickyTopPx,
            headerHeightPxState = rememberStudioGalleryListDerivedArgs.stickyHeaderHeightState,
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
        galleryRowsByGroup = rememberStudioGalleryListDerivedArgs.galleryRowsByGroup,
        generationPlaceholderRows = rememberStudioGalleryListDerivedArgs.generationPlaceholderRows,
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
            studioGroupSectionArgs = StudioGroupSectionArgs(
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
            ),
        )
    }
}

private data class StudioTrailingGenerationSectionIfNeededArgs(
    val derived: StudioGalleryListDerived,
    val groupedGallery: List<StudioGalleryGroup>,
    val isGenerating: Boolean,
    val activeGenerationPrompt: String?,
    val onMediaClick: (String) -> Unit,
    val onMediaLongClick: (String) -> Unit,
)

@OptIn(ExperimentalFoundationApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.studioTrailingGenerationSectionIfNeeded(
    studioTrailingGenerationSectionIfNeededArgs: StudioTrailingGenerationSectionIfNeededArgs,
) {
    if (
        studioTrailingGenerationSectionIfNeededArgs.isGenerating &&
            studioTrailingGenerationSectionIfNeededArgs.activeGenerationPrompt != null &&
            shouldShowStudioTrailingGenerationSection(studioTrailingGenerationSectionIfNeededArgs
                .groupedGallery, studioTrailingGenerationSectionIfNeededArgs
                    .isGenerating, studioTrailingGenerationSectionIfNeededArgs
                    .activeGenerationPrompt)
    ) {
        studioTrailingGenerationSection(
            studioTrailingGenerationSectionArgs = StudioTrailingGenerationSectionArgs(
                groupedGallery = studioTrailingGenerationSectionIfNeededArgs.groupedGallery,
                activeGenerationPrompt = studioTrailingGenerationSectionIfNeededArgs.activeGenerationPrompt,
                generationPlaceholderRows = studioTrailingGenerationSectionIfNeededArgs.derived.generationPlaceholderRows,
                expandedPromptHeaderKeys = studioTrailingGenerationSectionIfNeededArgs.derived.expandedPromptHeaderKeys,
                stickyHeaderLayout = studioTrailingGenerationSectionIfNeededArgs.derived.stickyHeaderLayout,
                onExpandedChange = studioTrailingGenerationSectionIfNeededArgs.derived.onExpandedChange,
                onMediaClick = studioTrailingGenerationSectionIfNeededArgs.onMediaClick,
                onMediaLongClick = studioTrailingGenerationSectionIfNeededArgs.onMediaLongClick,
            ),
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

private data class StudioPromptHeaderItemArgs(
    val headerKey: String,
    val prompt: String,
    val isExpanded: Boolean,
    val showSectionDivider: Boolean,
    val stickyHeaderLayout: State<StudioStickyHeaderLayout?>,
    val omitTopBorder: Boolean = false,
    val onExpandedChange: (String, Boolean) -> Unit,
)

@Composable
private fun StudioPromptHeaderItem(
    studioPromptHeaderItemArgs: StudioPromptHeaderItemArgs,
) {
    PromptHeaderDivider(
        prompt = studioPromptHeaderItemArgs.prompt,
        isExpanded = studioPromptHeaderItemArgs.isExpanded,
        onExpandedChange = { isExpanded -> studioPromptHeaderItemArgs.onExpandedChange(studioPromptHeaderItemArgs.headerKey, isExpanded) },
        omitTopBorder = studioPromptHeaderItemArgs.omitTopBorder,
        showSectionDivider = studioPromptHeaderItemArgs.showSectionDivider,
        modifier =
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = if (studioPromptHeaderItemArgs.stickyHeaderLayout.value?.key == studioPromptHeaderItemArgs.headerKey) 0f else 1f
                },
    )
}

private data class StudioGroupSectionArgs(
    val index: Int,
    val groupPrompt: String,
    val visibleRows: List<StudioGalleryRow>,
    val remainingPlaceholderRows: List<StudioGalleryRow>,
    val expandedPromptHeaderKeys: List<String>,
    val stickyHeaderLayout: State<StudioStickyHeaderLayout?>,
    val selectedIds: Set<String>,
    val onMediaClick: (String) -> Unit,
    val onMediaLongClick: (String) -> Unit,
    val onExpandedChange: (String, Boolean) -> Unit,
)

private fun androidx.compose.foundation.lazy.LazyListScope.studioGroupSection(
    studioGroupSectionArgs: StudioGroupSectionArgs,
) {
    val headerKey = studioPromptHeaderKey(groupIndex = studioGroupSectionArgs.index, prompt = studioGroupSectionArgs.groupPrompt)
    item(key = headerKey) {
        StudioPromptHeaderItem(
            studioPromptHeaderItemArgs = StudioPromptHeaderItemArgs(
                headerKey = headerKey,
                prompt = studioGroupSectionArgs.groupPrompt,
                isExpanded = headerKey in studioGroupSectionArgs.expandedPromptHeaderKeys,
                showSectionDivider = studioGroupSectionArgs.index > 0,
                stickyHeaderLayout = studioGroupSectionArgs.stickyHeaderLayout,
                onExpandedChange = studioGroupSectionArgs.onExpandedChange,
            ),
        )
    }

    studioVisibleRows(studioGroupSectionArgs.visibleRows, studioGroupSectionArgs.selectedIds, studioGroupSectionArgs
        .onMediaClick, studioGroupSectionArgs.onMediaLongClick)

    if (studioGroupSectionArgs.remainingPlaceholderRows.isNotEmpty()) {
        studioPlaceholderRows(studioGroupSectionArgs.remainingPlaceholderRows, studioGroupSectionArgs.index, studioGroupSectionArgs
            .onMediaClick, studioGroupSectionArgs.onMediaLongClick)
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
            galleryGridRowArgs = GalleryGridRowArgs(
                rowItems = row.mediaItems,
                selectedIds = selectedIds,
                placeholderCount = row.placeholderCount,
                onMediaClick = onMediaClick,
                onMediaLongClick = onMediaLongClick,
            ),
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
            galleryGridRowArgs = GalleryGridRowArgs(
                rowItems = emptyList(),
                selectedIds = emptySet(),
                placeholderCount = row.placeholderCount,
                onMediaClick = onMediaClick,
                onMediaLongClick = onMediaLongClick,
            ),
        )
    }
}

private data class StudioTrailingGenerationSectionArgs(
    val groupedGallery: List<StudioGalleryGroup>,
    val activeGenerationPrompt: String,
    val generationPlaceholderRows: List<List<Int>>,
    val expandedPromptHeaderKeys: List<String>,
    val stickyHeaderLayout: State<StudioStickyHeaderLayout?>,
    val onExpandedChange: (String, Boolean) -> Unit,
    val onMediaClick: (String) -> Unit,
    val onMediaLongClick: (String) -> Unit,
)

private fun androidx.compose.foundation.lazy.LazyListScope.studioTrailingGenerationSection(
    studioTrailingGenerationSectionArgs: StudioTrailingGenerationSectionArgs,
) {
    val headerKey =
        studioPromptHeaderKey(
            groupIndex = studioTrailingGenerationSectionArgs.groupedGallery.size,
            prompt = studioTrailingGenerationSectionArgs.activeGenerationPrompt,
        )
    item(key = headerKey) {
        StudioPromptHeaderItem(
            studioPromptHeaderItemArgs = StudioPromptHeaderItemArgs(
                headerKey = headerKey,
                prompt = studioTrailingGenerationSectionArgs.activeGenerationPrompt,
                isExpanded = headerKey in studioTrailingGenerationSectionArgs.expandedPromptHeaderKeys,
                showSectionDivider = studioTrailingGenerationSectionArgs.groupedGallery.isNotEmpty(),
                stickyHeaderLayout = studioTrailingGenerationSectionArgs.stickyHeaderLayout,
                onExpandedChange = studioTrailingGenerationSectionArgs.onExpandedChange,
            ),
        )
    }
    items(
        items = studioTrailingGenerationSectionArgs.generationPlaceholderRows,
        key = { row -> "$PLACEHOLDER_ROW_KEY_PREFIX${row.first()}" },
        contentType = { GALLERY_PLACEHOLDER_ROW_CONTENT_TYPE },
    ) { row ->
        GalleryGridRow(
            galleryGridRowArgs = GalleryGridRowArgs(
                rowItems = emptyList(),
                selectedIds = emptySet(),
                placeholderCount = row.size,
                onMediaClick = studioTrailingGenerationSectionArgs.onMediaClick,
                onMediaLongClick = studioTrailingGenerationSectionArgs.onMediaLongClick,
            ),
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
