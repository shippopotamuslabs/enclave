package com.browntowndev.enclave.feature.studio

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentOption
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

private const val SEGMENT_CROSSFADE_DURATION_MS = 180

@Composable
internal fun LibraryScreenBody(args: LibraryScreenBodyArgs) {
    if (args.state.selectedAlbumId != null) {
        LibraryAnimatedBody(
            LibraryAnimatedBodyArgs(
                state = args.state,
                derived = args.derived,
                albums = args.uiState.albums,
                topPadding = args.topPadding,
                onMediaItemMeasured = args.onMediaItemMeasured,
                onMediaClick = args.onMediaClick,
            ),
        )
        return
    }
    Column(modifier = Modifier.fillMaxSize().padding(top = args.topPadding + ShippopotamusSpacing.s8)) {
        EnclaveSegmentedControl(
            options =
                listOf(
                    EnclaveSegmentOption(label = "Media", icon = Icons.Default.PhotoLibrary),
                    EnclaveSegmentOption(label = "Documents", icon = Icons.Default.Description),
                ),
            selectedIndex = if (args.uiState.selectedSegment == LibrarySegmentUi.MEDIA) 0 else 1,
            onOptionSelected = { index ->
                val target = if (index == 0) LibrarySegmentUi.MEDIA else LibrarySegmentUi.DOCUMENTS
                if (target != args.uiState.selectedSegment) {
                    args.state.clearSelection()
                    args.state.selectedAlbumId = null
                    args.onSelectSegment(target)
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = ShippopotamusSpacing.s16),
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        LibrarySegmentCrossfade(args = args, modifier = Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun LibrarySegmentCrossfade(
    args: LibraryScreenBodyArgs,
    modifier: Modifier = Modifier,
) {
    Crossfade(
        targetState = args.uiState.selectedSegment,
        animationSpec = tween(durationMillis = SEGMENT_CROSSFADE_DURATION_MS),
        label = "library_segment_crossfade",
        modifier = modifier,
    ) { segment ->
        when (segment) {
            LibrarySegmentUi.MEDIA ->
                LibraryAnimatedBody(
                    LibraryAnimatedBodyArgs(
                        state = args.state,
                        derived = args.derived,
                        albums = args.uiState.albums,
                        topPadding = 0.dp,
                        onMediaItemMeasured = args.onMediaItemMeasured,
                        onMediaClick = args.onMediaClick,
                    ),
                )
            LibrarySegmentUi.DOCUMENTS -> LibraryDocumentsPlaceholder(isLoading = args.uiState.isLoading)
        }
    }
}
