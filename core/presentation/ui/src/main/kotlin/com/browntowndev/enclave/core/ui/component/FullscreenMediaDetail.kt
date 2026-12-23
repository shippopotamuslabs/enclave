package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDisabledActionTooltip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconTile
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveMediaActionButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.enclave.rememberEnclaveDisabledClick
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

const val FULLSCREEN_MEDIA_ANIMATE_DISABLED_TOOLTIP =
    "Your video model only supports text-to-video. Set an image-to-video model in Settings to animate."

const val FULLSCREEN_MEDIA_MORE_ACTIONS_LABEL = "More actions"

enum class FullscreenMediaActionPlacement {
    PrimaryBar,
    SheetOnly,
}

data class FullscreenMediaAction(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val disabledTooltip: String? = null,
    val isDestructive: Boolean = false,
    val placement: FullscreenMediaActionPlacement = FullscreenMediaActionPlacement.SheetOnly,
)

internal fun partitionFullscreenMediaActions(
    actions: List<FullscreenMediaAction>,
): Pair<List<FullscreenMediaAction>, List<FullscreenMediaAction>> {
    val primary = actions.filter { it.placement == FullscreenMediaActionPlacement.PrimaryBar }
    val sheet = actions.filter { it.placement == FullscreenMediaActionPlacement.SheetOnly }
    return primary to sheet
}

/**
 * Fullscreen media detail scaffold (ENC-427): the media stage is the spec's
 * true-black `mediaStage` role (sanctioned media exception, UI_DESIGN_SPEC
 * §1.4.1), and the close chrome is the canonical glazed app bar over the
 * media under Tonal (`EnclaveTabScaffold` overlay seam + `EnclaveGlassHost`
 * on the detail routes); without a glass host or under Neo the same bar
 * renders solid in-flow. [content] receives zero padding — the scaffold
 * owns the bar clearance in both modes, so callers apply no inset padding
 * of their own. Use [FullscreenMediaPagerContent] inside for the pager +
 * overlays.
 */
@Composable
fun FullscreenMediaDetailScaffold(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    emptyContent: @Composable () -> Unit = {
        val spec = EnclaveThemeAccessor.spec
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "Asset not found",
                style = spec.typography.bodyLarge,
                color = spec.colors.onMedia,
            )
        }
    },
    hasContent: Boolean,
    content: @Composable (contentPadding: PaddingValues) -> Unit,
) {
    val spec = EnclaveThemeAccessor.spec
    EnclaveTabScaffold(
        modifier = modifier,
        topBar = { FullscreenMediaDetailTopBar(onClose = onClose) },
        overlayTopBar = true,
        horizontalPadding = 0.dp,
    ) {
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(spec.colors.mediaStage),
        ) {
            if (hasContent) {
                content(PaddingValues(0.dp))
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    emptyContent()
                }
            }
        }
    }
}

@Composable
fun FullscreenMediaDetailTopBar(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spec = EnclaveThemeAccessor.spec
    EnclaveAppBarChrome(
        modifier = modifier,
        color = spec.colors.surfaceBase,
    ) {
        EnclaveSecondaryIconButton(
            onClick = onClose,
            icon = Icons.Default.Close,
            contentDescription = "Close",
            backgroundColor = spec.colors.surfaceRaised,
            iconTint = spec.colors.textPrimary,
        )
    }
}

@Composable
fun FullscreenMediaPagerContent(
    pagerState: PagerState,
    modifier: Modifier = Modifier,
    pageContent: @Composable (page: Int) -> Unit,
    pageActionsOverlay: @Composable (page: Int, overlayModifier: Modifier) -> Unit,
    floatingBottomContent: @Composable BoxScope.() -> Unit = {},
) {
    Box(modifier = modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
        ) { page ->
            Box(modifier = Modifier.fillMaxSize()) {
                pageContent(page)
                pageActionsOverlay(page, Modifier.align(Alignment.BottomCenter))
            }
        }
        floatingBottomContent()
    }
}

@Composable
fun FullscreenMediaActionsOverlay(
    prompt: String,
    actions: List<FullscreenMediaAction>,
    modifier: Modifier = Modifier,
) {
    var showActionsSheet by remember { mutableStateOf(false) }
    val (primaryActions, sheetActions) = remember(actions) { partitionFullscreenMediaActions(actions) }
    val spec = EnclaveThemeAccessor.spec

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, spec.colors.mediaStage.copy(alpha = 0.7f)),
                    ),
                ).padding(24.dp),
    ) {
        Text(
            text = prompt,
            style = spec.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = spec.colors.onMedia,
            maxLines = 3,
        )

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            primaryActions.forEach { action ->
                FullscreenMediaActionButton(
                    action = action,
                    showLabel = false,
                )
            }
            if (sheetActions.isNotEmpty()) {
                Spacer(modifier = Modifier.weight(1f))
                FullscreenMediaMoreButton(onClick = { showActionsSheet = true })
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showActionsSheet && sheetActions.isNotEmpty()) {
        FullscreenMediaActionsSheet(
            actions = sheetActions,
            onDismiss = { showActionsSheet = false },
        )
    }
}

@Composable
private fun FullscreenMediaMoreButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveMediaActionButton(
        icon = Icons.Default.MoreHoriz,
        label = FULLSCREEN_MEDIA_MORE_ACTIONS_LABEL,
        onClick = onClick,
        modifier = modifier,
        showLabel = false,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullscreenMediaActionsSheet(
    actions: List<FullscreenMediaAction>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
    ) {
        FullscreenMediaActionsSheetContent(
            actions = actions,
            onDismiss = onDismiss,
            onAction = { action ->
                onDismiss()
                action.onClick()
            },
        )
    }
}

/**
 * Sheet body for [FullscreenMediaActionsSheet] (header + action rows), split
 * out so screenshot tests can stage it in the shared sheet harness — a live
 * modal sheet records blank in the preview harness (ENC-444 precedent).
 */
@Composable
internal fun FullscreenMediaActionsSheetContent(
    actions: List<FullscreenMediaAction>,
    onDismiss: () -> Unit,
    onAction: (FullscreenMediaAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val regularActions = actions.filter { !it.isDestructive }
    val destructiveActions = actions.filter { it.isDestructive }

    Column(modifier = modifier.fillMaxWidth()) {
        EnclaveSheetHeader(
            title = "Actions",
            onDismiss = onDismiss,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            regularActions.forEach { action ->
                FullscreenMediaSheetActionRow(
                    action = action,
                    onClick = { onAction(action) },
                )
            }
            if (destructiveActions.isNotEmpty() && regularActions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
            }
            destructiveActions.forEach { action ->
                FullscreenMediaSheetActionRow(
                    action = action,
                    onClick = { onAction(action) },
                )
            }
        }
    }
}

@Composable
private fun FullscreenMediaSheetActionRow(
    action: FullscreenMediaAction,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveDisabledActionTooltip(
        enabled = action.enabled,
        disabledReason = action.disabledTooltip,
        modifier = modifier.fillMaxWidth(),
    ) {
        val handleClick = rememberEnclaveDisabledClick(enabled = action.enabled, onEnabledClick = onClick)
        val contentAlpha = if (action.enabled) 1f else 0.38f
        val spec = EnclaveThemeAccessor.spec
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .alpha(contentAlpha)
                    .enclaveSurface(
                        backgroundColor = spec.colors.surfaceRaised,
                        borderColor = enclaveBorderColor(),
                        withShadow = false,
                    ).clickable(enabled = action.enabled, onClick = handleClick)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FullscreenMediaSheetLeadingIcon(
                    icon = action.icon,
                    contentDescription = action.label,
                    isDestructive = action.isDestructive,
                )
                FullscreenMediaSheetActionLabel(action = action)
            }
        }
    }
}

@Composable
private fun RowScope.FullscreenMediaSheetActionLabel(action: FullscreenMediaAction) {
    val spec = EnclaveThemeAccessor.spec
    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = action.label,
            style = spec.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
            color = if (action.isDestructive) spec.colors.error else spec.colors.textPrimary,
        )
        if (!action.enabled && !action.disabledTooltip.isNullOrBlank()) {
            Text(
                text = action.disabledTooltip,
                style = spec.typography.bodySmall,
                color = spec.colors.textMuted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun FullscreenMediaSheetLeadingIcon(
    icon: ImageVector,
    contentDescription: String?,
    isDestructive: Boolean,
    modifier: Modifier = Modifier,
) {
    val spec = EnclaveThemeAccessor.spec
    if (isDestructive) {
        Box(
            modifier =
                modifier
                    .size(EnclaveThemeAccessor.iconTileSize)
                    .enclaveSurface(
                        backgroundColor = spec.colors.error,
                        borderColor = enclaveBorderColor(),
                        withShadow = false,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = spec.colors.onError,
            )
        }
    } else {
        EnclaveIconTile(
            icon = icon,
            contentDescription = contentDescription,
            modifier = modifier,
        )
    }
}

@Composable
fun FullscreenMediaActionButton(
    action: FullscreenMediaAction,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    EnclaveDisabledActionTooltip(
        enabled = action.enabled,
        disabledReason = action.disabledTooltip,
        modifier = modifier,
    ) {
        val handleClick = rememberEnclaveDisabledClick(enabled = action.enabled, onEnabledClick = action.onClick)
        EnclaveMediaActionButton(
            icon = action.icon,
            label = action.label,
            onClick = handleClick,
            enabled = action.enabled,
            isDestructive = action.isDestructive,
            showLabel = showLabel,
        )
    }
}
