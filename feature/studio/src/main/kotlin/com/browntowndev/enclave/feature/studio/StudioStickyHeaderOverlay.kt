package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import com.browntowndev.enclave.feature.studio.components.PromptHeaderDivider

@Composable
internal fun StudioStickyHeaderOverlay(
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
