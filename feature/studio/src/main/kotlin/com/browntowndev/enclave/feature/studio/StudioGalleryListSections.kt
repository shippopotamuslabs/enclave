package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.State

private const val PLACEHOLDER_ROW_KEY_PREFIX = "studio_placeholder_row_"
private const val GALLERY_ROW_CONTENT_TYPE = "gallery_row"
private const val GALLERY_PLACEHOLDER_ROW_CONTENT_TYPE = "gallery_placeholder_row"

internal fun androidx.compose.foundation.lazy.LazyListScope.studioGroupSection(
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

internal data class StudioTrailingGenerationSectionArgs(
    val groupedGallery: List<StudioGalleryGroup>,
    val activeGenerationPrompt: String,
    val generationPlaceholderRows: List<List<Int>>,
    val expandedPromptHeaderKeys: List<String>,
    val stickyHeaderLayout: State<StudioStickyHeaderLayout?>,
    val onExpandedChange: (String, Boolean) -> Unit,
    val onMediaClick: (String) -> Unit,
    val onMediaLongClick: (String) -> Unit,
)

internal fun androidx.compose.foundation.lazy.LazyListScope.studioTrailingGenerationSection(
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
