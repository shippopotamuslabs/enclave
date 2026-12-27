package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.component.EnclaveSkeletonBox
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.rememberEnclaveShimmer
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

private const val SKELETON_TITLE_WIDTH_FRACTION = 0.72f
private const val SKELETON_SUBTITLE_WIDTH_FRACTION = 0.44f

@Composable
internal fun AlbumSkeletonGrid(
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val shimmer =
        rememberEnclaveShimmer(
            baseColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.06f),
            highlightColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.16f),
            label = "library_shimmer",
        )

    LazyVerticalGrid(
        columns = GridCells.Fixed(ALBUM_GRID_COLUMNS),
        modifier = modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                start = ShippopotamusSpacing.s16,
                top = ShippopotamusSpacing.s4 + topPadding,
                end = ShippopotamusSpacing.s16,
                bottom = ShippopotamusSpacing.s16,
            ),
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        items(count = 6, key = { index -> "album-skeleton-$index" }, contentType = { "album_skeleton" }) {
            AlbumSkeletonItem(shimmer = shimmer)
        }
    }
}

@Composable
private fun AlbumSkeletonItem(
    shimmer: EnclaveShimmer,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        EnclaveSkeletonBox(
            shimmer = shimmer,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
            shape = EnclaveThemeAccessor.shapes.panel,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        EnclaveSkeletonBox(
            shimmer = shimmer,
            modifier =
                Modifier
                    .padding(horizontal = ShippopotamusSpacing.s8)
                    .fillMaxWidth(SKELETON_TITLE_WIDTH_FRACTION)
                    .height(16.dp),
            shape = EnclaveThemeAccessor.shapes.panel,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
        EnclaveSkeletonBox(
            shimmer = shimmer,
            modifier =
                Modifier
                    .padding(horizontal = ShippopotamusSpacing.s8)
                    .fillMaxWidth(SKELETON_SUBTITLE_WIDTH_FRACTION)
                    .height(12.dp),
            shape = EnclaveThemeAccessor.shapes.panel,
        )
    }
}

@Composable
internal fun LibraryDocumentsPlaceholder(
    isLoading: Boolean,
    modifier: Modifier = Modifier,
) {
    if (isLoading) {
        DocumentsSkeletonGrid(modifier = modifier)
        return
    }
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = ShippopotamusSpacing.s16),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                        borderColor = EnclaveThemeAccessor.colors.borderSubtle,
                        withShadow = false,
                        shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.largeCorner),
                    ).padding(ShippopotamusSpacing.s32),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
        ) {
            DocumentsEmptyIcon()
            Text(
                text = "Documents",
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = EnclaveThemeAccessor.colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Documents you create or receive will appear here.",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DocumentsEmptyIcon() {
    Box(
        modifier =
            Modifier
                .size(48.dp)
                .background(
                    color = EnclaveThemeAccessor.colors.surfaceSunken,
                    shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.mediumCorner),
                ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Description,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.accent,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun DocumentsSkeletonGrid(modifier: Modifier = Modifier) {
    val shimmer =
        rememberEnclaveShimmer(
            baseColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.06f),
            highlightColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.16f),
            label = "library_documents_shimmer",
        )
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = ShippopotamusSpacing.s16),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        EnclaveSkeletonBox(
            shimmer = shimmer,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(140.dp),
            shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.largeCorner),
        )
        repeat(3) {
            EnclaveSkeletonBox(
                shimmer = shimmer,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(64.dp),
                shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.mediumCorner),
            )
        }
    }
}

@Composable
internal fun EmptyAlbumContent(modifier: Modifier = Modifier) {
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
