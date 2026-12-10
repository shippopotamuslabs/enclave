package com.browntowndev.enclave.feature.history

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSettingsSection
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.shimmerEffect
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.model.chat.ChatId

private sealed interface HistoryOptionsState {
    data object Hidden : HistoryOptionsState

    data class Sheet(
        val chat: HistoryChat,
    ) : HistoryOptionsState

    data class Dialog(
        val chat: HistoryChat,
    ) : HistoryOptionsState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    uiState: HistoryUiState,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onBackClick: () -> Unit,
    onChatClick: (ChatId) -> Unit,
    onNewChatClick: () -> Unit,
    onStudioClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onDeleteChat: (ChatId) -> Unit,
    onRenameChat: (ChatId, String) -> Unit,
    onPinChat: (ChatId) -> Unit,
    onUnpinChat: (ChatId) -> Unit,
    onSettingsClick: () -> Unit,
) {
    var optionsState by remember { mutableStateOf<HistoryOptionsState>(HistoryOptionsState.Hidden) }
    val sheetState = rememberModalBottomSheetState()

    // Always compute shimmer — used for loading skeleton AND inline syncing items
    val shimmerBaseColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.05f)
    val shimmerHighlightColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.15f)

    val infiniteTransition = rememberInfiniteTransition(label = "shimmer")
    val shimmerProgress =
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1500, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "shimmerProgress",
        )

    // Glass-host route (ENC-425, ENC-421 seam): with an EnclaveGlassHost
    // above (ChatNavGraph) and the Tonal family, the content column is the
    // shared haze source and HistoryTopBar glazes over the chat list
    // scrolling beneath it; without a host (previews) or under Neo the seam
    // stays inactive and the bar renders solid in-flow. The list owns the
    // measured top clearance (chrome.top) only in overlay mode; the
    // scaffold applies the in-flow top padding itself otherwise.
    EnclaveTabScaffold(
        topBar = {
            EnclaveAppBarChrome {
                HistoryTopBar(
                    searchQuery = searchQuery,
                    onSearchQueryChange = onSearchQueryChange,
                    onBackClick = onBackClick,
                    onSettingsClick = onSettingsClick,
                )
            }
        },
        overlayTopBar = true,
        horizontalPadding = 0.dp,
    ) { chrome ->
        val navigationBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    top = chrome.top,
                    bottom = navigationBarsBottom,
                ),
        ) {
            item {
                EnclaveSettingsSection(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding)
                            .padding(top = 8.dp, bottom = ShippopotamusSpacing.s16),
                ) {
                    EnclaveNavRow(
                        title = "New Chat",
                        icon = Icons.Default.Edit,
                        onClick = onNewChatClick,
                    )
                    EnclaveNavRow(
                        title = "Studio",
                        icon = Icons.Default.AutoAwesome,
                        onClick = onStudioClick,
                    )
                    EnclaveNavRow(
                        title = "Gallery",
                        icon = Icons.Default.PhotoLibrary,
                        onClick = onGalleryClick,
                    )
                }
            }

            if (uiState.isLoading) {
                items(5, key = { index -> "history-skeleton-$index" }) {
                    HistoryChatSkeletonItem(
                        progressState = shimmerProgress,
                        baseColor = shimmerBaseColor,
                        highlightColor = shimmerHighlightColor,
                        modifier = historyListItemModifier(),
                    )
                }
            } else {
                if (uiState.pinnedChats.isNotEmpty()) {
                    item {
                        EnclaveSectionHeader(
                            text = "Pinned",
                            modifier = Modifier.padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
                        )
                    }
                    items(
                        items = uiState.pinnedChats,
                        key = { it.id.value },
                    ) { chat ->
                        if (chat.isSyncing) {
                            HistoryChatSkeletonItem(
                                progressState = shimmerProgress,
                                baseColor = shimmerBaseColor,
                                highlightColor = shimmerHighlightColor,
                                modifier = historyListItemModifier(),
                            )
                        } else {
                            HistoryChatItem(
                                chat = chat,
                                onClick = { onChatClick(chat.id) },
                                onShowOptions = {
                                    optionsState = HistoryOptionsState.Sheet(chat)
                                },
                                modifier = historyListItemModifier(),
                            )
                        }
                    }
                }

                if (uiState.otherChats.isNotEmpty()) {
                    item {
                        EnclaveSectionHeader(
                            text = "Recent",
                            modifier = Modifier.padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
                        )
                    }
                    items(
                        items = uiState.otherChats,
                        key = { it.id.value },
                    ) { chat ->
                        if (chat.isSyncing) {
                            HistoryChatSkeletonItem(
                                progressState = shimmerProgress,
                                baseColor = shimmerBaseColor,
                                highlightColor = shimmerHighlightColor,
                                modifier = historyListItemModifier(),
                            )
                        } else {
                            HistoryChatItem(
                                chat = chat,
                                onClick = { onChatClick(chat.id) },
                                onShowOptions = {
                                    optionsState = HistoryOptionsState.Sheet(chat)
                                },
                                modifier = historyListItemModifier(),
                            )
                        }
                    }
                }
            }
        }
    }

    when (val state = optionsState) {
        is HistoryOptionsState.Hidden -> {}
        is HistoryOptionsState.Sheet -> {
            EnclaveModalBottomSheet(
                onDismissRequest = {
                    if (optionsState is HistoryOptionsState.Sheet) {
                        optionsState = HistoryOptionsState.Hidden
                    }
                },
                sheetState = sheetState,
                modifier = Modifier.testTag("ChatOptionsBottomSheet"),
            ) {
                ChatOptionsContent(
                    isPinned = state.chat.isPinned,
                    onDelete = {
                        optionsState = HistoryOptionsState.Dialog(state.chat)
                    },
                    onRename = {
                        onRenameChat(state.chat.id, "Renamed Chat")
                        optionsState = HistoryOptionsState.Hidden
                    },
                    onUnpin = {
                        onUnpinChat(state.chat.id)
                        optionsState = HistoryOptionsState.Hidden
                    },
                    onPin = {
                        onPinChat(state.chat.id)
                        optionsState = HistoryOptionsState.Hidden
                    },
                )
            }
        }
        is HistoryOptionsState.Dialog -> {
            DeleteConfirmationDialog(
                onConfirm = {
                    onDeleteChat(state.chat.id)
                    optionsState = HistoryOptionsState.Hidden
                },
                onDismiss = {
                    optionsState = HistoryOptionsState.Hidden
                },
                modifier = Modifier.testTag("DeleteConfirmationDialog"),
            )
        }
    }
}

@Composable
private fun historyListItemModifier(): Modifier =
    Modifier
        .fillMaxWidth()
        .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding)
        .padding(bottom = ShippopotamusSpacing.s4)

@Composable
fun DeleteConfirmationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Delete Chat?",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(text = "This chat will be permanently deleted. This action cannot be undone.")
        },
        confirmButton = {
            EnclaveTextButton(
                text = "Delete",
                onClick = onConfirm,
                color = EnclaveThemeAccessor.colors.error,
                modifier = Modifier.testTag("ConfirmDeleteButton"),
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = "Cancel",
                onClick = onDismiss,
                color = EnclaveThemeAccessor.colors.textPrimary,
                modifier = Modifier.testTag("CancelDeleteButton"),
            )
        },
        modifier = modifier,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HistoryChatItem(
    chat: HistoryChat,
    onClick: () -> Unit,
    onShowOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = enclaveBorderColor()
    val backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised

    Row(
        modifier =
            modifier
                .enclaveSurface(
                    backgroundColor = backgroundColor,
                    borderColor = borderColor,
                    withShadow = false,
                ).combinedClickable(
                    onClick = onClick,
                    onLongClick = onShowOptions,
                ).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
        ) {
            Text(
                text = chat.name,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = chat.lastMessageDateTime,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }

        EnclaveIconButton(
            onClick = onShowOptions,
            icon = Icons.Default.MoreVert,
            contentDescription = "Options",
        )
    }
}

@Composable
internal fun HistoryChatSkeletonItem(
    progressState: State<Float>,
    baseColor: Color,
    highlightColor: Color,
    modifier: Modifier = Modifier,
) {
    val borderColor = enclaveBorderColor()
    val backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised

    Row(
        modifier =
            modifier
                .enclaveSurface(
                    backgroundColor = backgroundColor,
                    borderColor = borderColor,
                    withShadow = false,
                ).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .padding(vertical = 4.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth(0.7f)
                        .height(20.dp)
                        .clip(RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner))
                        .shimmerEffect(
                            progressState = progressState,
                            baseColor = baseColor,
                            highlightColor = highlightColor,
                        ),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth(0.4f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner))
                        .shimmerEffect(
                            progressState = progressState,
                            baseColor = baseColor,
                            highlightColor = highlightColor,
                        ),
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        Box(
            modifier =
                Modifier
                    .size(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .shimmerEffect(
                            progressState = progressState,
                            baseColor = baseColor,
                            highlightColor = highlightColor,
                        ),
            )
        }
    }
}

@Composable
private fun ChatOptionsContent(
    isPinned: Boolean,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onUnpin: () -> Unit,
    onPin: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = 32.dp),
    ) {
        BottomSheetOption(
            icon = Icons.Default.Delete,
            text = "Delete",
            contentColor = EnclaveThemeAccessor.colors.error,
            onClick = onDelete,
            modifier = Modifier.testTag("DeleteOption"),
        )
        BottomSheetOption(
            icon = Icons.Default.Edit,
            text = "Rename",
            onClick = onRename,
        )
        if (isPinned) {
            BottomSheetOption(
                icon = Icons.Outlined.PushPin,
                text = "Unpin",
                onClick = onUnpin,
            )
        } else {
            BottomSheetOption(
                icon = Icons.Default.PushPin,
                text = "Pin",
                onClick = onPin,
            )
        }
    }
}

@Composable
private fun BottomSheetOption(
    text: String,
    contentColor: Color = EnclaveThemeAccessor.colors.textPrimary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    // Non-simple content (icon + label): borderless clickable row preserving TextButton layout/tint.
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Row(
            modifier =
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .clickable(onClick = onClick)
                    .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Spacer(modifier = Modifier.width(16.dp))
            Text(text = text, style = EnclaveThemeAccessor.spec.typography.bodyLarge, color = contentColor)
        }
    }
}

@Composable
private fun BottomSheetOption(
    painter: Painter,
    text: String,
    contentColor: Color = EnclaveThemeAccessor.colors.textPrimary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BottomSheetOption(text, contentColor, onClick, modifier) {
        Icon(painter = painter, contentDescription = null)
    }
}

@Composable
private fun BottomSheetOption(
    icon: ImageVector,
    text: String,
    contentColor: Color = EnclaveThemeAccessor.colors.textPrimary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BottomSheetOption(text, contentColor, onClick, modifier) {
        Icon(imageVector = icon, contentDescription = null)
    }
}
