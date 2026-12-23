package com.browntowndev.enclave.feature.studio

internal const val GRID_COLUMNS = 2

internal data class StudioGalleryRow(
    val mediaItems: List<StudioMediaUi>,
    val placeholderCount: Int = 0,
)

internal data class StudioPromptHeaderInfo(
    val key: String,
    val prompt: String,
    val itemIndex: Int,
)

internal data class StudioVisibleListItemInfo(
    val key: Any,
    val offset: Int,
)

internal data class StudioStickyHeaderLayout(
    val key: String,
    val prompt: String,
    val yOffset: Int,
)

private const val GALLERY_HEADER_KEY_PREFIX = "studio_header_"
private const val GALLERY_ROW_KEY_PREFIX = "studio_gallery_row_"

internal fun studioGalleryRowKey(row: List<StudioMediaUi>): String = "$GALLERY_ROW_KEY_PREFIX${row.first().id}"

internal fun studioPromptHeaderKey(
    groupIndex: Int,
    prompt: String,
): String = "$GALLERY_HEADER_KEY_PREFIX${groupIndex}_$prompt"

internal fun computeStudioActiveGenerationRemainingPlaceholders(
    isGenerating: Boolean,
    lastSubmittedPrompt: String?,
    groupedGallery: List<StudioGalleryGroup>,
    expectedCount: Int,
    baselineMediaCount: Int,
): Int {
    if (!isGenerating || lastSubmittedPrompt.isNullOrBlank()) {
        return 0
    }

    val completedInBatch =
        groupedGallery
            .find { group -> group.prompt == lastSubmittedPrompt }
            ?.mediaItems
            ?.size
            ?.minus(baselineMediaCount)
            ?.coerceAtLeast(0)
            ?: 0

    return (expectedCount - completedInBatch).coerceAtLeast(0)
}

internal fun buildStudioGalleryRows(
    group: StudioGalleryGroup,
    placeholderCount: Int,
): List<StudioGalleryRow> {
    val mediaRows =
        group.mediaItems.chunked(GRID_COLUMNS).map { mediaItems ->
            StudioGalleryRow(mediaItems = mediaItems)
        }

    if (placeholderCount <= 0) {
        return mediaRows
    }

    val mutableRows = mediaRows.toMutableList()
    var remainingPlaceholders = placeholderCount
    val lastMediaRow = mutableRows.lastOrNull()
    if (lastMediaRow != null && lastMediaRow.mediaItems.size < GRID_COLUMNS) {
        val inlinePlaceholderCount =
            (GRID_COLUMNS - lastMediaRow.mediaItems.size)
                .coerceAtMost(remainingPlaceholders)
        mutableRows[mutableRows.lastIndex] = lastMediaRow.copy(placeholderCount = inlinePlaceholderCount)
        remainingPlaceholders -= inlinePlaceholderCount
    }

    while (remainingPlaceholders > 0) {
        val rowPlaceholderCount = remainingPlaceholders.coerceAtMost(GRID_COLUMNS)
        mutableRows.add(StudioGalleryRow(mediaItems = emptyList(), placeholderCount = rowPlaceholderCount))
        remainingPlaceholders -= rowPlaceholderCount
    }

    return mutableRows
}

internal fun buildStudioPromptHeaderInfo(
    groupedGallery: List<StudioGalleryGroup>,
    isGenerating: Boolean,
    activeGenerationPrompt: String?,
    generationPlaceholderCount: Int,
): List<StudioPromptHeaderInfo> {
    val headers = mutableListOf<StudioPromptHeaderInfo>()
    var itemIndex = 0

    groupedGallery.forEachIndexed { groupIndex, group ->
        val isActiveGenerationGroup =
            isStudioActiveGenerationGroup(
                groupPrompt = group.prompt,
                isGenerating = isGenerating,
                activeGenerationPrompt = activeGenerationPrompt,
            )
        val galleryRows =
            buildStudioGalleryRows(
                group = group,
                placeholderCount = if (isActiveGenerationGroup) generationPlaceholderCount else 0,
            )

        headers.add(
            StudioPromptHeaderInfo(
                key = studioPromptHeaderKey(groupIndex = groupIndex, prompt = group.prompt),
                prompt = group.prompt,
                itemIndex = itemIndex,
            ),
        )
        itemIndex += 1
        itemIndex += galleryRows.count { it.mediaItems.isNotEmpty() }
        itemIndex += galleryRows.count { it.mediaItems.isEmpty() }
    }

    if (
        activeGenerationPrompt != null &&
            shouldShowStudioTrailingGenerationSection(groupedGallery, isGenerating, activeGenerationPrompt)
    ) {
        headers.add(
            StudioPromptHeaderInfo(
                key = studioPromptHeaderKey(groupIndex = groupedGallery.size, prompt = activeGenerationPrompt),
                prompt = activeGenerationPrompt,
                itemIndex = itemIndex,
            ),
        )
    }

    return headers
}

internal fun isStudioActiveGenerationGroup(
    groupPrompt: String,
    isGenerating: Boolean,
    activeGenerationPrompt: String?,
): Boolean = isGenerating && groupPrompt == activeGenerationPrompt

internal fun shouldShowStudioTrailingGenerationSection(
    groupedGallery: List<StudioGalleryGroup>,
    isGenerating: Boolean,
    activeGenerationPrompt: String?,
): Boolean =
    isGenerating &&
        activeGenerationPrompt != null &&
        groupedGallery.none { group -> group.prompt == activeGenerationPrompt }

internal fun computeStudioGenerationPlaceholderScrollIndex(
    groupedGallery: List<StudioGalleryGroup>,
    isGenerating: Boolean,
    activeGenerationPrompt: String?,
    generationPlaceholderCount: Int,
): Int? {
    if (!isGenerating || activeGenerationPrompt.isNullOrBlank() || generationPlaceholderCount <= 0) {
        return null
    }

    val activeGroupIndex = groupedGallery.indexOfFirst { group -> group.prompt == activeGenerationPrompt }
    if (activeGroupIndex >= 0) {
        return activeGenerationScrollIndex(
            groupedGallery = groupedGallery,
            activeGroupIndex = activeGroupIndex,
            generationPlaceholderCount = generationPlaceholderCount,
        )
    }

    var itemIndex = 0
    groupedGallery.forEach { group ->
        val galleryRows = buildStudioGalleryRows(group = group, placeholderCount = 0)
        itemIndex += 1 + galleryRows.size
    }
    return itemIndex + 1
}

private fun activeGenerationScrollIndex(
    groupedGallery: List<StudioGalleryGroup>,
    activeGroupIndex: Int,
    generationPlaceholderCount: Int,
): Int? {
    var itemIndex = 0
    groupedGallery.forEachIndexed { groupIndex, group ->
        val galleryRows =
            buildStudioGalleryRows(
                group = group,
                placeholderCount = if (groupIndex == activeGroupIndex) generationPlaceholderCount else 0,
            )

        if (groupIndex == activeGroupIndex) {
            return activeGroupPlaceholderIndex(itemIndex = itemIndex + 1, galleryRows = galleryRows)
        }

        itemIndex += 1
        itemIndex += galleryRows.size
    }
    return null
}

private fun activeGroupPlaceholderIndex(
    itemIndex: Int,
    galleryRows: List<StudioGalleryRow>,
): Int? {
    val mediaRowCount = galleryRows.count { row -> row.mediaItems.isNotEmpty() }
    val lastMediaRow = galleryRows.lastOrNull { row -> row.mediaItems.isNotEmpty() }
    return when {
        lastMediaRow != null && lastMediaRow.placeholderCount > 0 ->
            itemIndex + mediaRowCount - 1
        galleryRows.any { row -> row.mediaItems.isEmpty() && row.placeholderCount > 0 } ->
            itemIndex + mediaRowCount
        else -> null
    }
}

internal fun updateStudioExpandedHeaderKeys(
    expandedHeaderKeys: List<String>,
    headerKey: String,
    isExpanded: Boolean,
): List<String> =
    when {
        isExpanded && headerKey !in expandedHeaderKeys -> expandedHeaderKeys + headerKey
        !isExpanded -> expandedHeaderKeys - headerKey
        else -> expandedHeaderKeys
    }

internal fun calculateStudioStickyHeaderLayout(
    headers: List<StudioPromptHeaderInfo>,
    firstVisibleItemIndex: Int,
    visibleItems: List<StudioVisibleListItemInfo>,
    stickyTopPx: Int,
    headerHeightPx: Int,
): StudioStickyHeaderLayout? {
    val currentHeader =
        headers.lastOrNull { header -> header.itemIndex <= firstVisibleItemIndex }
            ?: return null
    val currentVisibleHeader = visibleItems.firstOrNull { visibleItem -> visibleItem.key == currentHeader.key }
    if (currentVisibleHeader != null && currentVisibleHeader.offset > stickyTopPx) {
        return null
    }

    val nextVisibleHeaderOffset =
        visibleItems
            .filter { visibleItem -> headers.any { header -> header.key == visibleItem.key && header.key != currentHeader.key } }
            .minOfOrNull { visibleItem -> visibleItem.offset }
    val pushedOffset =
        nextVisibleHeaderOffset
            ?.let { offset -> (stickyTopPx + offset - headerHeightPx).coerceAtMost(stickyTopPx) }
            ?: stickyTopPx

    return StudioStickyHeaderLayout(
        key = currentHeader.key,
        prompt = currentHeader.prompt,
        yOffset = pushedOffset,
    )
}
