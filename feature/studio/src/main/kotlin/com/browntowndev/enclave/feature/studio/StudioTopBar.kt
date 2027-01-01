package com.browntowndev.enclave.feature.studio

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

// ENC-1439 keep (LongParameterList): a single holder for its 7 callbacks would itself exceed the constructor threshold, and splitting selection/media-type/navigation holders would fragment one top-bar surface.
@Suppress("LongParameterList")
@Composable
internal fun StudioTopBar(
    selectedCount: Int,
    mediaType: StudioMediaTypeUi,
    activeModelDisplayName: String?,
    isSettingsOpen: Boolean,
    onMediaTypeClick: () -> Unit,
    onClearSelection: () -> Unit,
    onSaveClick: () -> Unit,
    onShareClick: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveAppBarChrome(modifier = modifier) {
        StudioTopBarLeading(
            selectedCount = selectedCount,
            onClearSelection = onClearSelection,
            onNavigateToHistory = onNavigateToHistory,
        )
        StudioTopBarTitle(
            selectedCount = selectedCount,
            mediaType = mediaType,
            activeModelDisplayName = activeModelDisplayName,
            isSettingsOpen = isSettingsOpen,
            onMediaTypeClick = onMediaTypeClick,
        )
        StudioTopBarActions(
            selectedCount = selectedCount,
            onShareClick = onShareClick,
            onSaveClick = onSaveClick,
            onNavigateToLibrary = onNavigateToLibrary,
        )
    }
}

@Composable
private fun StudioTopBarLeading(
    selectedCount: Int,
    onClearSelection: () -> Unit,
    onNavigateToHistory: () -> Unit,
) {
    if (selectedCount > 0) {
        EnclaveIconButton(
            onClick = onClearSelection,
            icon = Icons.Default.Close,
            contentDescription = "Clear selection",
        )
    } else {
        EnclaveIconButton(
            onClick = onNavigateToHistory,
            icon = Icons.Default.Menu,
            contentDescription = "Open history",
        )
    }
}

@Composable
private fun RowScope.StudioTopBarTitle(
    selectedCount: Int,
    mediaType: StudioMediaTypeUi,
    activeModelDisplayName: String?,
    isSettingsOpen: Boolean,
    onMediaTypeClick: () -> Unit,
) {
    Box(
        modifier =
            if (selectedCount > 0) {
                Modifier.weight(1f)
            } else {
                Modifier
                    .weight(1f)
                    .clickable(onClick = onMediaTypeClick)
            },
        contentAlignment = Alignment.Center,
    ) {
        if (selectedCount > 0) {
            Text(
                text = "$selectedCount Selected",
                style = EnclaveThemeAccessor.spec.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        } else {
            StudioTopBarMediaTypeTitle(
                mediaType = mediaType,
                activeModelDisplayName = activeModelDisplayName,
                isSettingsOpen = isSettingsOpen,
            )
        }
    }
}

@Composable
private fun StudioTopBarMediaTypeTitle(
    mediaType: StudioMediaTypeUi,
    activeModelDisplayName: String?,
    isSettingsOpen: Boolean,
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (isSettingsOpen) 180f else 0f,
        label = "studioTopBarMediaTypeChevron",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = mediaType.displayName,
                style = EnclaveThemeAccessor.spec.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = "Change media type",
                tint = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
            )
        }
        activeModelDisplayName?.takeIf { it.isNotBlank() }?.let { modelName ->
            Text(
                text = modelName,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

@Composable
private fun StudioTopBarActions(
    selectedCount: Int,
    onShareClick: () -> Unit,
    onSaveClick: () -> Unit,
    onNavigateToLibrary: () -> Unit,
) {
    if (selectedCount > 0) {
        Row(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
            EnclaveIconButton(
                onClick = onShareClick,
                icon = Icons.Default.Share,
                contentDescription = "Share selected items",
            )
            EnclaveIconButton(
                onClick = onSaveClick,
                icon = Icons.AutoMirrored.Filled.DriveFileMove,
                contentDescription = "Save to album",
            )
        }
    } else {
        EnclaveIconButton(
            onClick = onNavigateToLibrary,
            icon = Icons.Default.PhotoLibrary,
            contentDescription = "Open library",
        )
    }
}

internal fun isGenerativeScrollThresholdVisible(
    galleryRowKeys: List<Any>,
    visibleItemKeys: List<Any>,
): Boolean {
    if (galleryRowKeys.size < 2) {
        return false
    }

    val rowIndexByKey = galleryRowKeys.withIndex().associate { it.value to it.index }
    val triggerRowIndex = galleryRowKeys.lastIndex - 1
    val visibleGalleryRowIndexes =
        visibleItemKeys.mapNotNull { visibleKey ->
            rowIndexByKey[visibleKey]
        }

    return visibleGalleryRowIndexes.any { index -> index >= triggerRowIndex }
}
