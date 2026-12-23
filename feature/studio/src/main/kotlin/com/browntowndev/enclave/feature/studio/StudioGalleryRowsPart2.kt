package com.browntowndev.enclave.feature.studio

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
