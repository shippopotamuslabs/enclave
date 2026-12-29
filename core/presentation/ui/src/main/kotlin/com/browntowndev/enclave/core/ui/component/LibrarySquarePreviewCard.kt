package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Square content-preview card (ENC-1277): a 1:1 preview surface on top, then
 * the title and meta line underneath, all inside one bordered surface. The
 * whole card is the tap target. Fallbacks keep the square, so a card never
 * changes shape because a preview is missing. Spacing and colours come from
 * theme tokens only; separation is a 1dp subtle border, never a shadow.
 */
@Composable
fun LibrarySquarePreviewCard(
    state: LibrarySquarePreviewCardState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val shape = EnclaveThemeAccessor.shapes.panel
    val gestureModifier =
        if (state.isDeleted) {
            Modifier
        } else if (onLongClick == null) {
            Modifier.clickable(onClickLabel = "Open ${state.title}", onClick = onClick)
        } else {
            Modifier.combinedClickable(
                onClickLabel = "Open ${state.title}",
                onClick = onClick,
                onLongClick = onLongClick,
            )
        }
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(EnclaveThemeAccessor.colors.surfaceRaised)
                .border(1.dp, EnclaveThemeAccessor.colors.borderSubtle, shape)
                .then(gestureModifier),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(EnclaveThemeAccessor.colors.surfaceSunken),
        ) {
            if (state.isDeleted) {
                DeletedPreviewTile(modifier = Modifier.fillMaxSize())
            } else {
                LibraryPreviewTile(
                    previewUri = state.previewUri,
                    badgeLabel = state.badgeLabel,
                    tileIcon = state.tileIcon,
                    excerpt = state.excerpt,
                    contentScale = state.contentScale,
                    textFamily = state.textFamily,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        SquareCardTexts(state = state)
    }
}

@Composable
private fun SquareCardTexts(state: LibrarySquarePreviewCardState) {
    Column(modifier = Modifier.padding(ShippopotamusSpacing.s12)) {
        Text(
            text = state.title,
            style =
                EnclaveThemeAccessor.spec.typography.bodyLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                ),
            color =
                if (state.isDeleted) {
                    EnclaveThemeAccessor.colors.textMuted
                } else {
                    EnclaveThemeAccessor.colors.textPrimary
                },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
        Text(
            text = state.metaLine,
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (state.showInteractiveChip && !state.isDeleted) {
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            Box(
                modifier =
                    Modifier
                        .clip(EnclaveThemeAccessor.shapes.pillShape)
                        .background(EnclaveThemeAccessor.colors.accentMuted)
                        .padding(horizontal = ShippopotamusSpacing.s12, vertical = ShippopotamusSpacing.s4),
            ) {
                Text(
                    text = "Interactive",
                    style = EnclaveThemeAccessor.spec.typography.labelSmall,
                    color = EnclaveThemeAccessor.colors.accent,
                )
            }
        }
    }
}

@Composable
private fun DeletedPreviewTile(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Icon(
            imageVector = Icons.Default.Delete,
            contentDescription = "Deleted document",
            tint = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.size(48.dp),
        )
    }
}
