package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBadge
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Shared Library preview surface (ENC-1089): renders the ingest preview asset
 * when present, else the stored text preview, else a clean type tile with the
 * type badge. Never a bare filename. Chat cards and Library grids consume
 * this one component; preview production lives in `LibraryPreviewPort`.
 * Text-family previews render as styled mini pages at card size (ENC-1281);
 * [compact] thumbs (list rows) keep the plain excerpt block instead.
 */
// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun LibraryPreviewTile(
    previewUri: String?,
    badgeLabel: String,
    tileIcon: LibraryPreviewTileIcon,
    excerpt: String? = null,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    compact: Boolean = false,
    textFamily: com.browntowndev.enclave.domain.model.library.LibraryTextFamily =
        com.browntowndev.enclave.domain.model.library.LibraryTextFamily.OTHER,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.background(EnclaveThemeAccessor.colors.surfaceRaised),
        contentAlignment = Alignment.Center,
    ) {
        when {
            previewUri != null -> {
                SubcomposeAsyncImage(
                    model = previewUri,
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = contentScale,
                    loading = { LibraryPreviewTileFallback(tileIcon = tileIcon) },
                    error = { LibraryPreviewTileFallback(tileIcon = tileIcon) },
                )
            }

            !excerpt.isNullOrBlank() -> {
                if (compact) {
                    PlainExcerptText(text = excerpt.replace(Regex("\\s+"), " ").trim(), maxLines = 3)
                } else {
                    TextFamilyPreview(textFamily = textFamily, excerpt = excerpt)
                }
            }

            else -> LibraryPreviewTileFallback(tileIcon = tileIcon)
        }
        EnclaveBadge(
            label = badgeLabel,
            containerColor = EnclaveThemeAccessor.colors.accent,
            contentColor = EnclaveThemeAccessor.colors.onAccent,
            textStyle = EnclaveThemeAccessor.spec.typography.artifactBadge,
            shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner),
            contentPadding = PaddingValues(horizontal = ShippopotamusSpacing.s4, vertical = 1.dp),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = ShippopotamusSpacing.s4),
        )
    }
}

/**
 * Display state for one square preview card (ENC-1277): rendered by chat
 * now and by the Library documents grid when ENC-1086 lands it. Page
 * previews (PDF, HTML, Office twins) use [ContentScale.Fit] so the whole
 * page shows (ENC-1280); photo thumbnails center-crop to fill. [metaLine]
 * starts with [badgeLabel] by construction at the mapping site.
 */
@Immutable
data class LibrarySquarePreviewCardState(
    val title: String,
    val metaLine: String,
    val previewUri: String?,
    val badgeLabel: String,
    val tileIcon: LibraryPreviewTileIcon,
    val excerpt: String? = null,
    val contentScale: ContentScale = ContentScale.Crop,
    val showInteractiveChip: Boolean = false,
    val textFamily: com.browntowndev.enclave.domain.model.library.LibraryTextFamily =
        com.browntowndev.enclave.domain.model.library.LibraryTextFamily.OTHER,
    /** Deleted backing document: muted icon tile, no tap target (ENC-1095). */
    val isDeleted: Boolean = false,
)

@Composable
private fun LibraryPreviewTileFallback(tileIcon: LibraryPreviewTileIcon) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize(),
    ) {
        Icon(
            imageVector = imageVectorFor(tileIcon),
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.accent,
            modifier = Modifier.size(28.dp),
        )
    }
}

private fun imageVectorFor(tileIcon: LibraryPreviewTileIcon) =
    when (tileIcon) {
        LibraryPreviewTileIcon.IMAGE -> Icons.Filled.Image
        LibraryPreviewTileIcon.VIDEO -> Icons.Filled.Movie
        LibraryPreviewTileIcon.WEB -> Icons.Filled.Language
        LibraryPreviewTileIcon.TEXT -> Icons.AutoMirrored.Filled.Article
        LibraryPreviewTileIcon.AUDIO -> Icons.Filled.MusicNote
        LibraryPreviewTileIcon.DOCUMENT -> Icons.Filled.Description
    }

@Preview(name = "Library preview tile light", showBackground = true)
@Composable
private fun LibraryPreviewTileLightPreview() {
    EnclaveTheme(darkTheme = false) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LibraryPreviewTile(
                previewUri = null,
                badgeLabel = "PDF",
                tileIcon = LibraryPreviewTileIcon.DOCUMENT,
                modifier = Modifier.size(56.dp, 76.dp),
            )
            LibraryPreviewTile(
                previewUri = null,
                badgeLabel = "MD",
                tileIcon = LibraryPreviewTileIcon.TEXT,
                excerpt = "Sync fixes and cache notes for files.",
                modifier = Modifier.size(56.dp, 76.dp),
            )
        }
    }
}

@Preview(name = "Library preview tile dark", showBackground = true)
@Composable
private fun LibraryPreviewTileDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LibraryPreviewTile(
                previewUri = null,
                badgeLabel = "XLSX",
                tileIcon = LibraryPreviewTileIcon.DOCUMENT,
                modifier = Modifier.size(56.dp, 76.dp),
            )
            LibraryPreviewTile(
                previewUri = null,
                badgeLabel = "HTML",
                tileIcon = LibraryPreviewTileIcon.WEB,
                modifier = Modifier.size(56.dp, 76.dp),
            )
        }
    }
}

@Composable
internal fun PlainExcerptText(
    text: String,
    maxLines: Int = 5,
) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxSize().padding(ShippopotamusSpacing.s8),
    )
}

/** Render state for [LibraryDocumentListRow] (ENC-1095, shared from ENC-1086). */
@androidx.compose.runtime.Immutable
data class LibraryDocumentListRowState(
    val title: String,
    val metaLine: String,
    val previewUri: String?,
    val badgeLabel: String,
    val tileIcon: LibraryPreviewTileIcon,
    val excerpt: String?,
    val contentScale: androidx.compose.ui.layout.ContentScale,
    val textFamily: com.browntowndev.enclave.domain.model.library.LibraryTextFamily,
    val showPinBadge: Boolean,
    val isInteractiveHtml: Boolean,
    val selected: Boolean = false,
)

