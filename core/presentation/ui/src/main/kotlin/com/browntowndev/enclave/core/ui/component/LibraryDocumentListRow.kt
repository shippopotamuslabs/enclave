package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Documents list row (ENC-1086): 88dp card, 64dp square thumb, title and
 * meta. Shared verbatim by the Library Documents list (studio) and the
 * History Pinned section (ENC-1095); callers supply gestures, an optional
 * [trailing] slot rendered in the Row after the texts, and an optional
 * long-press [menu] slot rendered over the row.
 */
// ENC-1489 keep (LongParameterList): state, gesture callbacks, and the trailing/menu slots are the row's distinct caller surface; Library uses trailing, History uses menu, grouping would hide that split.
@Suppress("LongParameterList")
@Composable
fun LibraryDocumentListRow(
    state: LibraryDocumentListRowState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
    menu: @Composable () -> Unit = {},
) {
    Box(modifier = modifier) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(88.dp)
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .background(EnclaveThemeAccessor.colors.surfaceRaised)
                    .border(
                        width = if (state.selected) 2.dp else 1.dp,
                        color =
                            if (state.selected) {
                                EnclaveThemeAccessor.colors.accent
                            } else {
                                EnclaveThemeAccessor.colors.borderSubtle
                            },
                        shape = EnclaveThemeAccessor.shapes.panel,
                    ).then(
                        if (onLongClick == null) {
                            Modifier.combinedClickable(
                                onClickLabel = "Open ${state.title}",
                                onClick = onClick,
                            )
                        } else {
                            Modifier.combinedClickable(
                                onClickLabel = "Open ${state.title}",
                                onClick = onClick,
                                onLongClickLabel = "More actions for ${state.title}",
                                onLongClick = onLongClick,
                            )
                        },
                    ).padding(ShippopotamusSpacing.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DocumentListThumb(state = state)
            Spacer(modifier = Modifier.size(ShippopotamusSpacing.s12))
            DocumentListTexts(state = state, modifier = Modifier.weight(1f))
            trailing()
        }
        menu()
    }
}

@Composable
private fun DocumentListThumb(state: LibraryDocumentListRowState) {
    Box {
        LibraryPreviewTile(
            previewUri = state.previewUri,
            badgeLabel = state.badgeLabel,
            tileIcon = state.tileIcon,
            excerpt = state.excerpt,
            contentScale = state.contentScale,
            compact = true,
            textFamily = state.textFamily,
            modifier =
                Modifier
                    .size(64.dp)
                    .clip(EnclaveThemeAccessor.shapes.thumbnailCorner),
        )
        if (state.selected) {
            LibrarySelectedCheckBadge(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-ShippopotamusSpacing.s4), y = ShippopotamusSpacing.s4),
            )
        }
    }
}

@Composable
private fun DocumentListTexts(
    state: LibraryDocumentListRowState,
    modifier: Modifier,
) {
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.showPinBadge) {
                LibraryPinBadge(modifier = Modifier)
                Spacer(modifier = Modifier.size(ShippopotamusSpacing.s4))
            }
            Text(
                text = state.title,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = EnclaveThemeAccessor.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        Text(
            text = state.metaLine,
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (state.isInteractiveHtml) {
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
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

/** Pin badge shared by document cards and rows (ENC-1086/ENC-1095). */
@Composable
fun LibraryPinBadge(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(EnclaveThemeAccessor.colors.surfaceBase.copy(alpha = 0.85f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.PushPin,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.accent,
            modifier = Modifier.size(14.dp),
        )
    }
}

/** Selection check badge shared by document cards and rows (ENC-1086/ENC-1095). */
@Composable
fun LibrarySelectedCheckBadge(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(EnclaveThemeAccessor.colors.accent),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.onAccent,
            modifier = Modifier.size(14.dp),
        )
    }
}

/**
 * The one LibraryItem-to-row derivation (ENC-1086/ENC-1095): meta line,
 * badge, tile icon, excerpt, and the Fit/Crop scale rule live here so the
 * Library list and History pinned rows cannot drift.
 */
fun com.browntowndev.enclave.domain.model.library.LibraryItem.toDocumentListRowState(nowMillis: Long): LibraryDocumentListRowState {
    val badgeLabel = libraryPreviewBadgeLabelFor(mimeType)
    val kind =
        com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy.kindFor(
            this,
            hasSidecarPreview = false,
        )
    return LibraryDocumentListRowState(
        title = title,
        metaLine =
            libraryMetaLine(
                badgeLabel = badgeLabel,
                sizeBytes = sizeBytes,
                modifiedAtMillis = modifiedAt,
                nowMillis = nowMillis,
            ),
        previewUri = previewUri,
        badgeLabel = badgeLabel,
        tileIcon = libraryPreviewTileIconFor(mimeType),
        excerpt = extractedText,
        contentScale =
            if (kind == com.browntowndev.enclave.domain.model.library.LibraryPreviewKind.PDF_PAGE ||
                kind == com.browntowndev.enclave.domain.model.library.LibraryPreviewKind.HTML_SNAPSHOT
            ) {
                androidx.compose.ui.layout.ContentScale.Fit
            } else {
                androidx.compose.ui.layout.ContentScale.Crop
            },
        textFamily = com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy.textFamilyForMimeType(mimeType),
        showPinBadge = pinnedInLibrary,
        isInteractiveHtml = isInteractiveHtml,
    )
}
