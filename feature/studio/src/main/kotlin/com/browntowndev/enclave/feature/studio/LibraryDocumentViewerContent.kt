package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import kotlinx.coroutines.delay

/**
 * Callback surface for the document viewer (ENC-1088). Vars with no-op
 * defaults so routes and previews set only the actions they wire.
 */
class LibraryDocumentViewerCallbacks {
    var onNavigateBack: () -> Unit = {}
    var onOpenInLibrary: () -> Unit = {}
    var onShare: () -> Unit = {}
    var onDelete: () -> Unit = {}
    var onTogglePinnedToHistory: () -> Unit = {}
    var onStateChanged: (String) -> Unit = {}
    var onPdfPageRequested: (Int) -> Unit = {}
    var onConsumeSnackbar: () -> Unit = {}
}

/** Overflow-menu choices in the document viewer top bar (ENC-1088). */
internal enum class LibraryDocumentViewerOverflowAction {
    OPEN_IN_LIBRARY,
    SHARE,
    TOGGLE_PIN_TO_HISTORY,
    DELETE,
}

/**
 * Fullscreen document viewer (ENC-1088, ENC-1486): living HTML in a
 * bridge-backed WebView, Office documents in a script-free WebView, paged
 * PDF renders, or a named error state (ENC-1314). The top bar offers Open
 * in Library, Share, Pin to History, and Delete.
 */
@Composable
internal fun LibraryDocumentViewerContent(
    state: LibraryDocumentViewerUiState,
    callbacks: LibraryDocumentViewerCallbacks,
    modifier: Modifier = Modifier,
) {
    val snackbarMessage = state.snackbarMessage
    LaunchedEffect(snackbarMessage) {
        if (snackbarMessage != null) {
            delay(SNACKBAR_TIMEOUT_MILLIS)
            callbacks.onConsumeSnackbar()
        }
    }
    Box(modifier = modifier.fillMaxSize().background(EnclaveThemeAccessor.colors.surfaceBase)) {
        Column(modifier = Modifier.fillMaxSize()) {
            LibraryDocumentViewerTopBar(
                title = state.title,
                pinnedToHistory = state.pinnedToHistory,
                onNavigateBack = callbacks.onNavigateBack,
            ) { action ->
                when (action) {
                    LibraryDocumentViewerOverflowAction.OPEN_IN_LIBRARY -> callbacks.onOpenInLibrary()
                    LibraryDocumentViewerOverflowAction.SHARE -> callbacks.onShare()
                    LibraryDocumentViewerOverflowAction.TOGGLE_PIN_TO_HISTORY -> callbacks.onTogglePinnedToHistory()
                    LibraryDocumentViewerOverflowAction.DELETE -> callbacks.onDelete()
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LibraryDocumentViewerBody(
                    state = state,
                    callbacks = callbacks,
                )
            }
        }
        if (snackbarMessage != null) {
            Snackbar(
                modifier = Modifier.align(Alignment.BottomCenter).padding(ShippopotamusSpacing.s16),
            ) {
                Text(text = snackbarMessage)
            }
        }
    }
}

@Composable
private fun LibraryDocumentViewerTopBar(
    title: String,
    pinnedToHistory: Boolean,
    onNavigateBack: () -> Unit,
    onOverflowAction: (LibraryDocumentViewerOverflowAction) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    EnclaveAppBarChrome(color = EnclaveThemeAccessor.colors.surfaceBase) {
        EnclaveIconButton(
            onClick = onNavigateBack,
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Go back",
        )
        Text(
            text = title,
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = ShippopotamusSpacing.s8),
        )
        Box {
            EnclaveIconButton(
                onClick = { menuExpanded = true },
                icon = Icons.Filled.MoreVert,
                contentDescription = "More options",
            )
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                LibraryDocumentViewerMenuItems(
                    pinnedToHistory = pinnedToHistory,
                    onAction = { action ->
                        menuExpanded = false
                        onOverflowAction(action)
                    },
                )
            }
        }
    }
}

@Composable
private fun LibraryDocumentViewerMenuItems(
    pinnedToHistory: Boolean,
    onAction: (LibraryDocumentViewerOverflowAction) -> Unit,
) {
    DropdownMenuItem(
        text = { Text("Open in Library") },
        onClick = { onAction(LibraryDocumentViewerOverflowAction.OPEN_IN_LIBRARY) },
    )
    DropdownMenuItem(
        text = { Text("Share") },
        onClick = { onAction(LibraryDocumentViewerOverflowAction.SHARE) },
    )
    DropdownMenuItem(
        text = { Text(if (pinnedToHistory) "Unpin from History" else "Pin to History") },
        onClick = { onAction(LibraryDocumentViewerOverflowAction.TOGGLE_PIN_TO_HISTORY) },
    )
    DropdownMenuItem(
        text = { Text("Delete") },
        onClick = { onAction(LibraryDocumentViewerOverflowAction.DELETE) },
    )
}

@Composable
private fun LibraryDocumentViewerBody(
    state: LibraryDocumentViewerUiState,
    callbacks: LibraryDocumentViewerCallbacks,
) {
    when (val content = state.content) {
        LibraryDocumentContent.Loading -> {
            LibraryDocumentViewerSkeleton()
        }
        is LibraryDocumentContent.Html -> {
            LivingHtmlWebView(
                htmlText = content.htmlText,
                initialStateJson = content.initialStateJson,
                onStateChanged = callbacks.onStateChanged,
                modifier = Modifier.fillMaxSize(),
            )
        }
        is LibraryDocumentContent.Office -> {
            OfficeDocumentWebView(
                htmlText = content.htmlText,
                modifier = Modifier.fillMaxSize(),
            )
        }
        is LibraryDocumentContent.Pdf -> {
            if (content.pageCount > 0) {
                LibraryDocumentPdfPages(
                    pdfContent = content,
                    onPdfPageRequested = callbacks.onPdfPageRequested,
                )
            } else {
                LibraryDocumentError(message = "This PDF could not be opened. Its file may be missing or damaged.")
            }
        }
        is LibraryDocumentContent.Error -> {
            LibraryDocumentError(message = content.message)
        }
    }
}

/** Terminal open failure (ENC-1314): names the problem; never a placeholder tile. */
@Composable
private fun LibraryDocumentError(message: String) {
    Box(
        modifier = Modifier.fillMaxSize().background(EnclaveThemeAccessor.colors.surfaceBase),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = ShippopotamusSpacing.s24),
        ) {
            Icon(
                imageVector = Icons.Filled.Error,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textMuted,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        }
    }
}

@Composable
private fun LibraryDocumentViewerSkeleton(modifier: Modifier = Modifier) {
    val colors = EnclaveThemeAccessor.colors
    Column(
        modifier = modifier.fillMaxSize().background(colors.surfaceSunken).padding(ShippopotamusSpacing.s16),
    ) {
        ViewerSkeletonBar(modifier = Modifier.fillMaxWidth(SKELETON_TITLE_FRACTION))
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        ViewerSkeletonBar(modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
        ViewerSkeletonBar(modifier = Modifier.fillMaxWidth(SKELETON_LINE_FRACTION))
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
        ViewerSkeletonBar(modifier = Modifier.fillMaxWidth(SKELETON_SHORT_LINE_FRACTION))
    }
}

@Composable
private fun ViewerSkeletonBar(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier
                .height(ShippopotamusSpacing.s16)
                .clip(EnclaveThemeAccessor.shapes.thumbnailCorner)
                .background(EnclaveThemeAccessor.colors.surfaceRaised),
    )
}

@Composable
private fun LibraryDocumentPdfPages(
    pdfContent: LibraryDocumentContent.Pdf,
    onPdfPageRequested: (Int) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(EnclaveThemeAccessor.colors.surfaceSunken),
        contentPadding = PaddingValues(ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        items(pdfContent.pageCount, key = { index -> index }) { pageIndex ->
            LibraryDocumentPdfPage(
                pageBitmap = pdfContent.pdfPages[pageIndex],
                pageNumber = pageIndex + 1,
                onRequested = { onPdfPageRequested(pageIndex) },
            )
        }
    }
}

@Composable
private fun LibraryDocumentPdfPagePlaceholder() {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .aspectRatio(PDF_PAGE_ASPECT_RATIO)
                .border(1.dp, EnclaveThemeAccessor.colors.borderSubtle, EnclaveThemeAccessor.shapes.thumbnailCorner)
                .clip(EnclaveThemeAccessor.shapes.thumbnailCorner)
                .background(EnclaveThemeAccessor.colors.surfaceRaised),
    )
}

@Composable
private fun LibraryDocumentPdfPage(
    pageBitmap: ImageBitmap?,
    pageNumber: Int,
    onRequested: () -> Unit,
) {
    if (pageBitmap == null) {
        LaunchedEffect(pageNumber) { onRequested() }
        LibraryDocumentPdfPagePlaceholder()
        return
    }
    Image(
        bitmap = pageBitmap,
        contentDescription = "Page $pageNumber",
        contentScale = ContentScale.FillWidth,
        modifier =
            Modifier
                .fillMaxWidth()
                .border(1.dp, EnclaveThemeAccessor.colors.borderSubtle, EnclaveThemeAccessor.shapes.thumbnailCorner)
                .clip(EnclaveThemeAccessor.shapes.thumbnailCorner),
    )
}

private const val SNACKBAR_TIMEOUT_MILLIS: Long = 4_000L
private const val SKELETON_TITLE_FRACTION: Float = 0.5f
private const val SKELETON_LINE_FRACTION: Float = 0.8f
private const val SKELETON_SHORT_LINE_FRACTION: Float = 0.65f
private const val PDF_PAGE_ASPECT_RATIO: Float = 0.707f
