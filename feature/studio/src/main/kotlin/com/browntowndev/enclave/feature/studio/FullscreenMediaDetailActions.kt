package com.browntowndev.enclave.feature.studio

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Share
import com.browntowndev.enclave.core.ui.component.FULLSCREEN_MEDIA_ANIMATE_DISABLED_TOOLTIP
import com.browntowndev.enclave.core.ui.component.FullscreenMediaAction
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionPlacement
import com.browntowndev.enclave.domain.model.config.MediaCapability

internal fun fullscreenSaveAction(onSave: () -> Unit): FullscreenMediaAction =
    FullscreenMediaAction(
        icon = Icons.Default.Download,
        label = "Save",
        onClick = onSave,
        placement = FullscreenMediaActionPlacement.PrimaryBar,
    )

internal fun fullscreenShareAction(onShare: () -> Unit): FullscreenMediaAction =
    FullscreenMediaAction(
        icon = Icons.Default.Share,
        label = "Share",
        onClick = onShare,
        placement = FullscreenMediaActionPlacement.PrimaryBar,
    )

internal fun fullscreenEditAction(
    placement: FullscreenMediaActionPlacement,
    onEdit: () -> Unit,
): FullscreenMediaAction =
    FullscreenMediaAction(
        icon = Icons.Default.Edit,
        label = "Edit",
        onClick = onEdit,
        placement = placement,
    )

internal fun fullscreenAnimateActions(
    mediaType: MediaCapability,
    hasImageToVideoModel: Boolean,
    onAnimate: () -> Unit,
    onQuickAnimate: () -> Unit,
): List<FullscreenMediaAction> {
    if (mediaType != MediaCapability.IMAGE) return emptyList()
    val disabledTooltip =
        if (!hasImageToVideoModel) FULLSCREEN_MEDIA_ANIMATE_DISABLED_TOOLTIP else null
    return listOf(
        FullscreenMediaAction(
            icon = Icons.Default.Movie,
            label = "Animate",
            onClick = onAnimate,
            enabled = hasImageToVideoModel,
            disabledTooltip = disabledTooltip,
            placement = FullscreenMediaActionPlacement.SheetOnly,
        ),
        FullscreenMediaAction(
            icon = Icons.Default.FastForward,
            label = "Quick Animate",
            onClick = onQuickAnimate,
            enabled = hasImageToVideoModel,
            disabledTooltip = disabledTooltip,
            placement = FullscreenMediaActionPlacement.SheetOnly,
        ),
    )
}

internal fun fullscreenDeleteAction(onDelete: () -> Unit): FullscreenMediaAction =
    FullscreenMediaAction(
        icon = Icons.Default.Delete,
        label = "Delete",
        onClick = onDelete,
        isDestructive = true,
        placement = FullscreenMediaActionPlacement.SheetOnly,
    )
