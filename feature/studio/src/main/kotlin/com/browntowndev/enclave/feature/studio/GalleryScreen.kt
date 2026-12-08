package com.browntowndev.enclave.feature.studio

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.browntowndev.enclave.core.ui.component.VideoThumbnail
import com.browntowndev.enclave.core.ui.component.dialog.AddAlbumDialog
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.dialog.RenameAlbumDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionMark
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.sheet.MoveToAlbumBottomSheet
import com.browntowndev.enclave.core.ui.component.shimmerEffect
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.core.ui.util.loadVideoFrame
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.port.repository.DEFAULT_GALLERY_ALBUM_ID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val ALBUM_GRID_COLUMNS = 2
private const val ALBUM_COVER_GRID_COLUMNS = 2

@Composable
fun GalleryRoute(
    onNavigateBack: () -> Unit,
    onNavigateToDetail: (String, String) -> Unit,
    viewModel: GalleryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    GalleryScreen(
        uiState = uiState,
        onBackClick = onNavigateBack,
        onMediaClick = onNavigateToDetail,
        onAddAlbum = viewModel::addAlbum,
        onRenameAlbum = viewModel::renameAlbum,
        onDeleteAlbums = viewModel::deleteAlbums,
        onShareMedia = viewModel::shareMedia,
        onMediaItemMeasured = viewModel::onMediaItemMeasured,
        onDeleteMedia = viewModel::deleteMedia,
        onMoveMedia = viewModel::moveMediaToAlbum,
    )
}

@Composable
fun GalleryScreen(
    uiState: GalleryUiState,
    onBackClick: () -> Unit,
    onMediaClick: (String, String) -> Unit,
    onAddAlbum: (String) -> Unit,
    onRenameAlbum: (String, String) -> Unit,
    onDeleteAlbums: (Set<String>) -> Unit,
    onShareMedia: (Set<String>) -> Unit,
    onMediaItemMeasured: (String, Float) -> Unit,
    onDeleteMedia: (Set<String>) -> Unit,
    onMoveMedia: (Set<String>, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var isAddAlbumDialogOpen by rememberSaveable { mutableStateOf(false) }
    var isRenameAlbumDialogOpen by rememberSaveable { mutableStateOf(false) }
    var selectedAlbumId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedAlbumIds by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var selectedMediaItemIds by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var showMoveBottomSheet by rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showDeleteAlbumsDialog by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    val selectedAlbum =
        remember(uiState.albums, selectedAlbumId) {
            uiState.albums.firstOrNull { album -> album.id == selectedAlbumId }
        }
    val videoItems =
        remember(uiState.albums) {
            uiState.albums
                .flatMap { album -> album.items }
                .filter { item -> item.mediaType == MediaCapability.VIDEO }
                .distinctBy { item -> item.id }
        }
    val videoThumbnailKey =
        remember(videoItems) {
            videoItems.joinToString(separator = "|") { item -> "${item.id}:${item.bestUri}" }
        }
    val videoThumbnailCache by produceState(
        // A gallery with no videos has no thumbnails to wait for: start
        // populated instead of flashing the skeleton for one frame (the
        // block below re-enters loading whenever the key gains videos).
        initialValue = VideoThumbnailCache(isLoading = videoItems.isNotEmpty()),
        key1 = videoThumbnailKey,
    ) {
        // Reset to loading state when the key changes to show placeholders while computing
        if (videoItems.isNotEmpty()) {
            value = VideoThumbnailCache(frames = value.frames, isLoading = true)
        }

        value =
            if (videoItems.isEmpty()) {
                VideoThumbnailCache(isLoading = false)
            } else {
                val frames =
                    withContext(Dispatchers.IO) {
                        videoItems.associate { item ->
                            item.id to
                                loadVideoFrame(
                                    localUri = item.bestUri?.toString() ?: "",
                                    context = context,
                                )
                        }
                    }
                VideoThumbnailCache(
                    frames = frames,
                    isLoading = false,
                )
            }
    }
    val isPreparingGallery = uiState.isLoading || videoThumbnailCache.isLoading

    // Glass-host route (ENC-428, ENC-421 seam): with an EnclaveGlassHost
    // above (StudioNavGraph) and the Tonal family, the content column is
    // the shared haze source and GalleryTopBar glazes over the album grid
    // scrolling beneath it; without a host (previews) or under Neo the seam
    // stays inactive and the bar renders solid in-flow. The grids own the
    // measured top clearance (chrome.top) only in overlay mode; the
    // scaffold applies the in-flow top padding itself otherwise.
    EnclaveTabScaffold(
        modifier = modifier,
        overlayTopBar = true,
        horizontalPadding = 0.dp,
        topBar = {
            val selectionCount = selectedMediaItemIds.size + selectedAlbumIds.size
            val isDefaultAlbumSelected = DEFAULT_GALLERY_ALBUM_ID in selectedAlbumIds
            GalleryTopBar(
                title = selectedAlbum?.name ?: "Gallery",
                selectedItemCount = selectionCount,
                selectedMediaItemCount = selectedMediaItemIds.size,
                showAddAlbumIcon = selectedAlbumId == null,
                showRenameAlbumIcon =
                    selectedAlbumId != null &&
                        selectedAlbumId != DEFAULT_GALLERY_ALBUM_ID &&
                        selectedMediaItemIds.isEmpty(),
                showDeleteIcon = selectionCount > 0 && !isDefaultAlbumSelected,
                onBackClick = {
                    if (selectedMediaItemIds.isNotEmpty()) {
                        selectedMediaItemIds = emptySet()
                    } else if (selectedAlbumIds.isNotEmpty()) {
                        selectedAlbumIds = emptySet()
                    } else if (selectedAlbumId != null) {
                        selectedAlbumId = null
                    } else {
                        onBackClick()
                    }
                },
                onClearSelectionClick = {
                    selectedMediaItemIds = emptySet()
                    selectedAlbumIds = emptySet()
                },
                onAddAlbumClick = { isAddAlbumDialogOpen = true },
                onRenameClick = { isRenameAlbumDialogOpen = true },
                onShareClick = { onShareMedia(selectedMediaItemIds) },
                onMoveClick = { showMoveBottomSheet = true },
                onDeleteClick = {
                    if (selectedAlbumIds.isNotEmpty()) {
                        showDeleteAlbumsDialog = true
                    } else {
                        showDeleteDialog = true
                    }
                },
            )
        },
    ) { chrome ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize(),
        ) {
            AnimatedContent(
                targetState = selectedAlbum,
                label = "album_transition",
                contentKey = { it?.id ?: "root" },
                transitionSpec = {
                    if (targetState != null) {
                        (
                            slideIntoContainer(
                                towards = AnimatedContentTransitionScope.SlideDirection.Up,
                                animationSpec = spring(dampingRatio = 0.8f, stiffness = 300f),
                            ) + fadeIn(tween(250))
                        ).togetherWith(
                            scaleOut(targetScale = 0.92f, animationSpec = tween(250)) + fadeOut(tween(250)),
                        )
                    } else {
                        (scaleIn(initialScale = 0.92f, animationSpec = tween(250)) + fadeIn(tween(250))).togetherWith(
                            slideOutOfContainer(
                                towards = AnimatedContentTransitionScope.SlideDirection.Down,
                                animationSpec = spring(dampingRatio = 0.8f, stiffness = 300f),
                            ) + fadeOut(tween(250)),
                        )
                    }
                },
            ) { targetAlbum ->
                if (isPreparingGallery && targetAlbum == null) {
                    AlbumSkeletonGrid(
                        topPadding = chrome.top,
                    )
                } else if (targetAlbum == null) {
                    AlbumGrid(
                        albums = uiState.albums,
                        selectedAlbumIds = selectedAlbumIds,
                        videoThumbnails = videoThumbnailCache.frames,
                        onAlbumClick = { albumId ->
                            if (selectedAlbumIds.isNotEmpty()) {
                                selectedAlbumIds =
                                    if (albumId in selectedAlbumIds) {
                                        selectedAlbumIds - albumId
                                    } else {
                                        selectedAlbumIds + albumId
                                    }
                            } else {
                                selectedAlbumId = albumId
                            }
                        },
                        onAlbumSelectionToggled = { albumId ->
                            selectedAlbumIds = if (albumId in selectedAlbumIds) selectedAlbumIds - albumId else selectedAlbumIds + albumId
                        },
                        topPadding = chrome.top,
                    )
                } else {
                    AlbumItemGrid(
                        album = targetAlbum,
                        selectedMediaItemIds = selectedMediaItemIds,
                        videoThumbnails = videoThumbnailCache.frames,
                        onMediaItemMeasured = onMediaItemMeasured,
                        onMediaItemClick = { itemId ->
                            onMediaClick(targetAlbum.id, itemId)
                        },
                        onMediaItemSelectionToggled = { itemId ->
                            selectedMediaItemIds =
                                if (itemId in selectedMediaItemIds) {
                                    selectedMediaItemIds - itemId
                                } else {
                                    selectedMediaItemIds + itemId
                                }
                        },
                        topPadding = chrome.top,
                    )
                }
            }
        }
    }

    if (isAddAlbumDialogOpen) {
        AddAlbumDialog(
            onDismiss = { isAddAlbumDialogOpen = false },
            onConfirm = { albumName ->
                onAddAlbum(albumName)
                isAddAlbumDialogOpen = false
            },
        )
    }

    if (isRenameAlbumDialogOpen && selectedAlbum != null) {
        RenameAlbumDialog(
            currentName = selectedAlbum.name,
            onDismiss = { isRenameAlbumDialogOpen = false },
            onConfirm = { newName ->
                onRenameAlbum(selectedAlbum.id, newName)
                isRenameAlbumDialogOpen = false
            },
        )
    }

    if (showMoveBottomSheet) {
        MoveToAlbumBottomSheet(
            albums = uiState.albums.map { it.toAlbumSelectionItem() },
            onDismiss = { showMoveBottomSheet = false },
            onMoveToAlbum = { targetAlbumId ->
                onMoveMedia(selectedMediaItemIds, targetAlbumId)
                selectedMediaItemIds = emptySet()
                showMoveBottomSheet = false
            },
            onAddAlbum = { newAlbumName ->
                onAddAlbum(newAlbumName)
            },
            title = "Move to Album",
        )
    }

    if (showDeleteDialog) {
        DeleteDialog(
            itemCount = selectedMediaItemIds.size,
            onDismiss = { showDeleteDialog = false },
            onConfirm = {
                onDeleteMedia(selectedMediaItemIds)
                selectedMediaItemIds = emptySet()
                showDeleteDialog = false
            },
        )
    }

    if (showDeleteAlbumsDialog) {
        DeleteAlbumsDialog(
            itemCount = selectedAlbumIds.size,
            onDismiss = { showDeleteAlbumsDialog = false },
            onConfirm = {
                onDeleteAlbums(selectedAlbumIds)
                selectedAlbumIds = emptySet()
                showDeleteAlbumsDialog = false
            },
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun GalleryTopBar(
    title: String,
    selectedItemCount: Int,
    selectedMediaItemCount: Int,
    showAddAlbumIcon: Boolean,
    showRenameAlbumIcon: Boolean,
    showDeleteIcon: Boolean,
    onBackClick: () -> Unit,
    onClearSelectionClick: () -> Unit,
    onAddAlbumClick: () -> Unit,
    onRenameClick: () -> Unit,
    onShareClick: () -> Unit,
    onMoveClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveAppBarChrome(modifier = modifier) {
        if (selectedItemCount > 0) {
            EnclaveIconButton(
                onClick = onClearSelectionClick,
                icon = Icons.Default.Close,
                contentDescription = "Clear selection",
            )
        } else {
            EnclaveIconButton(
                onClick = onBackClick,
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
            )
        }
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (selectedItemCount > 0) "$selectedItemCount Selected" else title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = EnclaveThemeAccessor.spec.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        }
        if (selectedItemCount > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
                if (selectedMediaItemCount > 0) {
                    EnclaveIconButton(
                        onClick = onShareClick,
                        icon = Icons.Default.Share,
                        contentDescription = "Share",
                    )
                }
                EnclaveIconButton(
                    onClick = onMoveClick,
                    icon = Icons.AutoMirrored.Filled.DriveFileMove,
                    contentDescription = "Move",
                )
                if (showDeleteIcon) {
                    EnclaveIconButton(
                        onClick = onDeleteClick,
                        icon = Icons.Default.Delete,
                        contentDescription = "Delete",
                    )
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
                if (showRenameAlbumIcon) {
                    EnclaveIconButton(
                        onClick = onRenameClick,
                        icon = Icons.Default.Edit,
                        contentDescription = "Rename album",
                    )
                }
                if (showAddAlbumIcon) {
                    EnclaveIconButton(
                        onClick = onAddAlbumClick,
                        icon = Icons.Default.Add,
                        contentDescription = "Add album",
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumGrid(
    albums: List<GalleryAlbumUi>,
    selectedAlbumIds: Set<String>,
    videoThumbnails: Map<String, Bitmap?>,
    onAlbumClick: (String) -> Unit,
    onAlbumSelectionToggled: (String) -> Unit,
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(ALBUM_GRID_COLUMNS),
        modifier = modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                start = EnclaveThemeAccessor.screenHorizontalPadding,
                top = ShippopotamusSpacing.s4 + topPadding,
                end = EnclaveThemeAccessor.screenHorizontalPadding,
                bottom = EnclaveThemeAccessor.screenHorizontalPadding,
            ),
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        items(
            items = albums,
            key = { album -> album.id },
        ) { album ->
            AlbumCard(
                album = album,
                isSelected = album.id in selectedAlbumIds,
                selectionModeActive = selectedAlbumIds.isNotEmpty(),
                videoThumbnails = videoThumbnails,
                onClick = { onAlbumClick(album.id) },
                onSelectionToggled = { onAlbumSelectionToggled(album.id) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCard(
    album: GalleryAlbumUi,
    isSelected: Boolean,
    selectionModeActive: Boolean,
    videoThumbnails: Map<String, Bitmap?>,
    onClick: () -> Unit,
    onSelectionToggled: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val padding by animateDpAsState(
        targetValue = if (isSelected) ShippopotamusSpacing.s12 else 0.dp,
        label = "selection_padding",
    )
    val cornerRadius by animateDpAsState(
        targetValue = EnclaveThemeAccessor.shapes.extraSmallCorner,
        label = "selection_corner_radius",
    )
    val coverShape = RoundedCornerShape(cornerRadius)

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(padding)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onSelectionToggled,
                ),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(coverShape),
        ) {
            AlbumCover(
                items = album.coverItems,
                videoThumbnails = videoThumbnails,
                modifier = Modifier.fillMaxWidth(),
            )
            if (selectionModeActive) {
                EnclaveSelectionMark(
                    selected = isSelected,
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(ShippopotamusSpacing.s8),
                )
            }
        }
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        Column(modifier = Modifier.padding(horizontal = ShippopotamusSpacing.s8)) {
            Text(
                text = album.name,
                style = EnclaveThemeAccessor.spec.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${album.itemCount} ${if (album.itemCount == 1) "item" else "items"}",
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AlbumCover(
    items: List<StudioMediaUi>,
    videoThumbnails: Map<String, Bitmap?>,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .aspectRatio(1f)
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ),
    ) {
        if (items.isEmpty()) {
            EmptyAlbumCover()
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(ALBUM_COVER_GRID_COLUMNS),
                userScrollEnabled = false,
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(
                    items = items,
                    key = { item -> item.id },
                ) { item ->
                    AlbumCoverItem(
                        item = item,
                        videoThumbnail = videoThumbnails[item.id],
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyAlbumCover(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Image,
            contentDescription = null,
            modifier = Modifier.size(36.dp),
            tint = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
private fun AlbumCoverItem(
    item: StudioMediaUi,
    videoThumbnail: Bitmap?,
    modifier: Modifier = Modifier,
) {
    val itemModifier = modifier.aspectRatio(1f)

    if (item.mediaType == MediaCapability.VIDEO) {
        VideoThumbnail(
            videoUri = item.bestUri?.toString() ?: "",
            thumbnail = videoThumbnail,
            contentDescription = item.prompt,
            modifier = itemModifier,
        )
    } else if (item.mediaType == MediaCapability.MUSIC) {
        Box(
            modifier =
                itemModifier.background(
                    Brush.verticalGradient(
                        colors =
                            listOf(
                                EnclaveThemeAccessor.colors.accent.copy(alpha = 0.3f),
                                EnclaveThemeAccessor.colors.mediaStage,
                            ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.onMedia,
                modifier = Modifier.size(24.dp),
            )
        }
    } else {
        AsyncImage(
            model = item.bestUri,
            contentDescription = null,
            modifier = itemModifier,
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun AlbumItemGrid(
    album: GalleryAlbumUi,
    selectedMediaItemIds: Set<String>,
    videoThumbnails: Map<String, Bitmap?>,
    onMediaItemMeasured: (String, Float) -> Unit,
    onMediaItemClick: (String) -> Unit,
    onMediaItemSelectionToggled: (String) -> Unit,
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    if (album.items.isEmpty()) {
        EmptyAlbumContent(modifier = modifier.fillMaxSize())
        return
    }

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(ALBUM_GRID_COLUMNS),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topPadding),
    ) {
        items(
            items = album.items,
            key = { item -> item.id },
            contentType = { "media_item" },
        ) { item ->
            AlbumMediaItem(
                item = item,
                isSelected = item.id in selectedMediaItemIds,
                selectionModeActive = selectedMediaItemIds.isNotEmpty(),
                videoThumbnail = videoThumbnails[item.id],
                onMediaItemMeasured = onMediaItemMeasured,
                onClick = { onMediaItemClick(item.id) },
                onSelectionToggled = { onMediaItemSelectionToggled(item.id) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumMediaItem(
    item: StudioMediaUi,
    isSelected: Boolean,
    selectionModeActive: Boolean,
    videoThumbnail: Bitmap?,
    onMediaItemMeasured: (String, Float) -> Unit,
    onClick: () -> Unit,
    onSelectionToggled: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val padding by animateDpAsState(
        targetValue = if (isSelected) ShippopotamusSpacing.s12 else 0.dp,
        label = "selection_padding",
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (isSelected) EnclaveThemeAccessor.shapes.extraSmallCorner else 0.dp,
        label = "selection_corner_radius",
    )
    val tileShape = RoundedCornerShape(cornerRadius)

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .aspectRatio(item.aspectRatio ?: 1.0f)
                .combinedClickable(
                    onClick = {
                        if (selectionModeActive) {
                            onSelectionToggled()
                        } else {
                            onClick()
                        }
                    },
                    onLongClick = {
                        onSelectionToggled()
                    },
                ).padding(padding)
                .then(
                    if (isSelected) {
                        Modifier.border(
                            width = EnclaveThemeAccessor.spec.surfacePolicy.outlinedBorderWidth,
                            color = enclaveBorderColor(),
                            shape = tileShape,
                        )
                    } else {
                        Modifier
                    },
                ),
    ) {
        if (item.isAwaitingDownload) {
            DownloadingTile(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(tileShape),
            )
        } else if (item.mediaType == MediaCapability.VIDEO) {
            VideoThumbnail(
                videoUri = item.localUri,
                thumbnail = videoThumbnail,
                contentDescription = item.prompt,
                onThumbnailMeasured = { aspectRatio ->
                    onMediaItemMeasured(item.id, aspectRatio)
                },
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(tileShape),
            )
        } else if (item.mediaType == MediaCapability.MUSIC) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(tileShape)
                        .background(
                            Brush.verticalGradient(
                                colors =
                                    listOf(
                                        EnclaveThemeAccessor.colors.accent.copy(alpha = 0.3f),
                                        EnclaveThemeAccessor.colors.mediaStage,
                                    ),
                            ),
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.onMedia,
                    modifier = Modifier.size(48.dp),
                )
            }
        } else {
            AsyncImage(
                model = item.localUri,
                contentDescription = null,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(tileShape),
                contentScale = ContentScale.Crop,
                onState = { state ->
                    if (state is AsyncImagePainter.State.Success) {
                        val size = state.painter.intrinsicSize
                        if (size.width > 0 && size.height > 0) {
                            onMediaItemMeasured(item.id, size.width / size.height)
                        }
                    }
                },
            )
        }
        if (item.mediaType != MediaCapability.IMAGE) {
            Box(
                modifier =
                    Modifier
                        .padding(ShippopotamusSpacing.s8)
                        .align(Alignment.BottomEnd)
                        .enclaveSurface(
                            backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                            borderColor = enclaveBorderColor(),
                            withShadow = false,
                        ),
            ) {
                Icon(
                    imageVector =
                        when (item.mediaType) {
                            MediaCapability.VIDEO -> Icons.Default.Videocam
                            else -> Icons.Default.MusicNote
                        },
                    contentDescription = null,
                    tint = EnclaveThemeAccessor.colors.textPrimary,
                    modifier =
                        Modifier
                            .padding(4.dp)
                            .size(16.dp),
                )
            }
        }

        if (selectionModeActive) {
            EnclaveSelectionMark(
                selected = isSelected,
                modifier =
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(ShippopotamusSpacing.s8),
            )
        }
    }
}

@Composable
private fun DownloadingTile(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier.background(EnclaveThemeAccessor.colors.surfaceSunken.copy(alpha = 0.4f)),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(28.dp),
            strokeWidth = 2.5.dp,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

private data class VideoThumbnailCache(
    val frames: Map<String, Bitmap?> = emptyMap(),
    val isLoading: Boolean = true,
)

@Composable
private fun AlbumSkeletonGrid(
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "gallery_shimmer")
    val progress =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec =
                infiniteRepeatable(
                    animation =
                        tween(
                            durationMillis = 1500,
                            easing = LinearEasing,
                        ),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "gallery_shimmer_progress",
        )
    val baseColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.06f)
    val highlightColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.16f)

    LazyVerticalGrid(
        columns = GridCells.Fixed(ALBUM_GRID_COLUMNS),
        modifier = modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                start = EnclaveThemeAccessor.screenHorizontalPadding,
                top = ShippopotamusSpacing.s4 + topPadding,
                end = EnclaveThemeAccessor.screenHorizontalPadding,
                bottom = EnclaveThemeAccessor.screenHorizontalPadding,
            ),
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        items(count = 6) {
            AlbumSkeletonItem(
                progress = progress,
                baseColor = baseColor,
                highlightColor = highlightColor,
            )
        }
    }
}

@Composable
private fun AlbumSkeletonItem(
    progress: State<Float>,
    baseColor: Color,
    highlightColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .shimmerEffect(
                        progressState = progress,
                        baseColor = baseColor,
                        highlightColor = highlightColor,
                    ),
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        Box(
            modifier =
                Modifier
                    .padding(horizontal = 8.dp)
                    .fillMaxWidth(0.72f)
                    .height(16.dp)
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .shimmerEffect(
                        progressState = progress,
                        baseColor = baseColor,
                        highlightColor = highlightColor,
                    ),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier =
                Modifier
                    .padding(horizontal = 8.dp)
                    .fillMaxWidth(0.44f)
                    .height(12.dp)
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .shimmerEffect(
                        progressState = progress,
                        baseColor = baseColor,
                        highlightColor = highlightColor,
                    ),
        )
    }
}

@Composable
private fun EmptyAlbumContent(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.padding(ShippopotamusSpacing.s32),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "No items yet",
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
internal fun DeleteDialog(
    itemCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Media") },
        text = { Text("Are you sure you want to delete $itemCount selected items? This action cannot be undone.") },
        confirmButton = {
            EnclaveTextButton(
                text = "Delete",
                onClick = onConfirm,
                color = EnclaveThemeAccessor.colors.error,
            )
        },
        dismissButton = {
            EnclaveTextButton(text = "Cancel", onClick = onDismiss)
        },
        modifier = modifier,
    )
}

@Composable
internal fun DeleteAlbumsDialog(
    itemCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete Albums") },
        text = { Text("Delete $itemCount album(s)? Media inside will be moved to the Default Album.") },
        confirmButton = {
            EnclaveTextButton(
                text = "Delete",
                onClick = onConfirm,
                color = EnclaveThemeAccessor.colors.error,
            )
        },
        dismissButton = {
            EnclaveTextButton(text = "Cancel", onClick = onDismiss)
        },
        modifier = modifier,
    )
}

@Suppress("UnusedPrivateMember")
@Preview(showBackground = true)
@Composable
private fun GalleryScreenPopulatedPreview() {
    EnclaveTheme(darkTheme = true) {
        GalleryScreen(
            uiState =
                GalleryUiState(
                    albums =
                        listOf(
                            GalleryAlbumUi(
                                id = DEFAULT_GALLERY_ALBUM_ID,
                                name = "Default Album",
                                items = previewGalleryItems(),
                            ),
                            GalleryAlbumUi(
                                id = "album-1",
                                name = "Moodboards",
                                items = emptyList(),
                            ),
                        ),
                ),
            onBackClick = {},
            onMediaClick = { _, _ -> },
            onAddAlbum = {},
            onRenameAlbum = { _, _ -> },
            onDeleteAlbums = {},
            onShareMedia = {},
            onDeleteMedia = {},
            onMoveMedia = { _, _ -> },
            onMediaItemMeasured = { _, _ -> },
        )
    }
}

private fun previewGalleryItems(): List<StudioMediaUi> =
    (1..4).map { index ->
        StudioMediaUi(
            id = "preview-$index",
            localUri = "",
            prompt = "Preview",
            mediaType = MediaCapability.IMAGE,
            createdAt = index.toLong(),
        )
    }
