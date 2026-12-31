package com.browntowndev.enclave.feature.studio

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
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

internal data class LibraryScreenBodyArgs(
    val uiState: LibraryUiState,
    val derived: LibraryDerived,
    val selectedAlbumIds: Set<String>,
    val selectedMediaItemIds: Set<String>,
    val topPadding: androidx.compose.ui.unit.Dp,
    val onMediaItemMeasured: (String, Float) -> Unit,
    val onMediaClick: (String, String) -> Unit,
    val onAlbumClick: (String) -> Unit,
    val onAlbumSelectionToggled: (String) -> Unit,
    val onMediaItemSelectionToggled: (String) -> Unit,
    val onSelectSegment: (LibrarySegmentUi) -> Unit,
    val documentsController: LibraryDocumentsController?,
    val onDocumentClick: (String, String) -> Unit,
)

@Composable
internal fun LibraryScreenBody(args: LibraryScreenBodyArgs) {
    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = args.derived.selectedAlbum,
            label = "album_transition",
            contentKey = { it?.id ?: "root" },
            transitionSpec = { libraryAlbumTransition(targetState) },
        ) { targetAlbum ->
            if (targetAlbum != null) {
                AlbumItemGrid(
                    albumItemGridArgs =
                        AlbumItemGridArgs(
                            album = targetAlbum,
                            selectedMediaItemIds = args.selectedMediaItemIds,
                            videoThumbnails = args.derived.frames,
                            onMediaItemMeasured = args.onMediaItemMeasured,
                            onMediaItemClick = { itemId -> args.onMediaClick(targetAlbum.id, itemId) },
                            onMediaItemSelectionToggled = args.onMediaItemSelectionToggled,
                            topPadding = args.topPadding,
                        ),
                )
            } else {
                LibraryRootBody(args = args)
            }
        }
    }
}

@Composable
private fun LibraryRootBody(args: LibraryScreenBodyArgs) {
    val segments = LibrarySegmentUi.entries
    Column(modifier = Modifier.fillMaxSize().padding(top = args.topPadding + ShippopotamusSpacing.s8)) {
        EnclaveSegmentedControl(
            options = segments.map { it.toSegmentOption() },
            selectedIndex = segments.indexOf(args.uiState.selectedSegment).coerceAtLeast(0),
            onOptionSelected = { index -> segments.getOrNull(index)?.let(args.onSelectSegment) },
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
    val isMediaActive = args.uiState.selectedSegment == LibrarySegmentUi.MEDIA
    Crossfade(
        targetState = args.uiState.selectedSegment,
        animationSpec = tween(durationMillis = SEGMENT_CROSSFADE_DURATION_MS),
        label = "library_segment_crossfade",
        modifier = modifier,
    ) { segment ->
        when (segment) {
            LibrarySegmentUi.MEDIA -> LibraryRootMediaContent(args = args, isInteractive = isMediaActive)
            LibrarySegmentUi.DOCUMENTS ->
                LibraryDocumentsContent(
                    state = args.uiState.documents,
                    callbacks = rememberDocumentsCallbacks(args.documentsController),
                    onDocumentClick = { item ->
                        args.onDocumentClick(item.folderId ?: "", item.id)
                    },
                )
        }
    }
}

@Composable
private fun LibraryRootMediaContent(
    args: LibraryScreenBodyArgs,
    isInteractive: Boolean,
) {
    if (args.derived.isPreparingLibrary) {
        AlbumSkeletonGrid(topPadding = 0.dp)
        return
    }
    AlbumGrid(
        albumGridArgs =
            AlbumGridArgs(
                albums = args.uiState.albums,
                selectedAlbumIds = args.selectedAlbumIds,
                videoThumbnails = args.derived.frames,
                onAlbumClick = { albumId -> if (isInteractive) args.onAlbumClick(albumId) },
                onAlbumSelectionToggled = { albumId -> if (isInteractive) args.onAlbumSelectionToggled(albumId) },
                topPadding = 0.dp,
            ),
    )
}

private fun LibrarySegmentUi.toSegmentOption(): EnclaveSegmentOption =
    when (this) {
        LibrarySegmentUi.MEDIA -> EnclaveSegmentOption(label = "Media", icon = Icons.Default.PhotoLibrary)
        LibrarySegmentUi.DOCUMENTS -> EnclaveSegmentOption(label = "Documents", icon = Icons.Default.Description)
    }

/** Memoized documents callbacks for the segment content (ENC-1086). */
@Composable
private fun rememberDocumentsCallbacks(
    controller: LibraryDocumentsController?,
): LibraryDocumentsCallbacks =
    androidx.compose.runtime.remember(controller) {
        controller?.toCallbacks() ?: LibraryDocumentsCallbacks()
    }
