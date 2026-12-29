package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Immutable
import androidx.compose.ui.layout.ContentScale
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.component.libraryMetaLine
import com.browntowndev.enclave.core.ui.component.LibrarySquarePreviewCardState
import com.browntowndev.enclave.core.ui.component.libraryPreviewTileIconFor
import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.library.LibraryDocumentFormat
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.browntowndev.enclave.domain.model.library.LibraryPreviewKind
import com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy

/**
 * Chat row chip for a generated artifact — no domain types in composable parameters.
 *
 * Preview fields (ENC-1089) come from the ingest preview pipeline: the chat
 * artifact and the Library item are one record, so [libraryItemId] deep-links
 * to that item and [previewUri]/[excerpt] render its stored preview asset.
 * The card itself is the shared square preview card (ENC-1277): [metaLine]
 * is the type, size, and edited line under the title.
 */
@Immutable
data class ArtifactCardUiModel(
    val artifactId: String,
    val title: String,
    val documentJson: String,
    val badgeLabel: String,
    val metaLine: String,
    val libraryItemId: String? = null,
    val previewUri: String? = null,
    val mimeType: String = "",
    val excerpt: String? = null,
    val previewIcon: LibraryPreviewTileIcon = LibraryPreviewTileIcon.DOCUMENT,
    /** Page previews letterbox whole; fills center-crop (ENC-1280 over ENC-1277). */
    val previewContentScale: ContentScale = ContentScale.Crop,
    /** Backing document was deleted; the card renders a deleted state (ENC-1095). */
    val isDeleted: Boolean = false,
)

/** Maps this chat card onto the shared square preview card (ENC-1277). */
fun ArtifactCardUiModel.toSquarePreviewCardState(): LibrarySquarePreviewCardState =
    LibrarySquarePreviewCardState(
        title = title,
        metaLine = metaLine,
        previewUri = previewUri,
        badgeLabel = badgeLabel,
        tileIcon = previewIcon,
        excerpt = if (previewUri == null && !isDeleted) excerpt else null,
        contentScale = previewContentScale,
        textFamily = LibraryPreviewPolicy.textFamilyForMimeType(mimeType),
        isDeleted = isDeleted,
    )

fun ArtifactGenerationRequest.toArtifactCardUiModel(nowMillis: Long): ArtifactCardUiModel {
    val stored = storedPreview
    val resolvedMimeType = stored?.mimeType ?: LibraryMimeResolver.mimeTypeForArtifactFormat(targetFormat)
    return artifactCardUiModel(
        ArtifactCardFields(
            artifactId = artifactId,
            title = title,
            documentJson = content,
            mimeType = resolvedMimeType,
            previewUri = stored?.previewUri,
            excerpt = stored?.extractedText,
            sizeBytes = stored?.sizeBytes ?: 0L,
            modifiedAtMillis = stored?.modifiedAtMillis ?: 0L,
            fitPreview = stored?.fitPreview ?: false,
            deleted = stored?.deleted ?: false,
            nowMillis = nowMillis,
            // Only a row read back from a persisted LibraryItem deep-links; live
            // generation rows keep the export wizard flow.
            libraryItemId = if (stored != null) artifactId else null,
        ),
    )
}

/**
 * Library file card (ENC-1089): the same card the chat artifact uses renders a
 * [LibraryItem] directly, so docgen artifacts and CAC files share one surface.
 */
fun LibraryItem.toArtifactCardUiModel(nowMillis: Long): ArtifactCardUiModel =
    artifactCardUiModel(
        ArtifactCardFields(
            artifactId = id,
            title = title,
            documentJson = documentJson.orEmpty(),
            mimeType = mimeType,
            previewUri = previewUri,
            excerpt = extractedText,
            sizeBytes = sizeBytes,
            modifiedAtMillis = modifiedAt,
            fitPreview =
                LibraryPreviewPolicy.kindFor(this, hasSidecarPreview = false).let { kind ->
                    kind == LibraryPreviewKind.PDF_PAGE || kind == LibraryPreviewKind.HTML_SNAPSHOT
                },
            deleted = false,
            nowMillis = nowMillis,
            libraryItemId = id,
        ),
    )

private data class ArtifactCardFields(
    val artifactId: String,
    val title: String,
    val documentJson: String,
    val mimeType: String,
    val previewUri: String?,
    val excerpt: String?,
    val sizeBytes: Long,
    val modifiedAtMillis: Long,
    val fitPreview: Boolean,
    val deleted: Boolean,
    val nowMillis: Long,
    val libraryItemId: String?,
)

private fun artifactCardUiModel(fields: ArtifactCardFields): ArtifactCardUiModel {
    val badgeLabel = LibraryPreviewPolicy.badgeLabelFor(fields.mimeType)
    val format = LibraryMimeResolver.documentFormatFor(fields.mimeType, isInteractiveHtml = false)
    return ArtifactCardUiModel(
        artifactId = fields.artifactId,
        title = fields.title,
        documentJson = fields.documentJson,
        badgeLabel = badgeLabel,
        metaLine =
            if (fields.deleted) {
                "Deleted"
            } else {
                libraryMetaLine(
                    badgeLabel = badgeLabel,
                    sizeBytes = fields.sizeBytes,
                    modifiedAtMillis = fields.modifiedAtMillis,
                    nowMillis = fields.nowMillis,
                )
            },
        // Deleted cards carry no link or preview asset (ENC-1095 defense in depth).
        libraryItemId = if (fields.deleted) null else fields.libraryItemId,
        previewUri = if (fields.deleted) null else fields.previewUri,
        mimeType = fields.mimeType,
        excerpt = fields.excerpt,
        previewIcon = libraryPreviewTileIconFor(fields.mimeType),
        previewContentScale =
            if (fields.fitPreview || format == LibraryDocumentFormat.PDF || format == LibraryDocumentFormat.HTML) {
                ContentScale.Fit
            } else {
                ContentScale.Crop
            },
        isDeleted = fields.deleted,
    )
}

enum class ArtifactExportWizardStep {
    CHOOSE_FORMAT,
    CHOOSE_DESTINATION,
}

enum class WizardExportFormat {
    PDF,
    WORD,
    BOTH,
}

enum class WizardExportDestination {
    SHARE,
    DOWNLOAD,
}

sealed class ArtifactExportSheetState {
    data object Hidden : ArtifactExportSheetState()

    data class Visible(
        val messageId: String,
        val artifactId: String,
        val title: String,
        val step: ArtifactExportWizardStep,
        val selectedFormat: WizardExportFormat?,
        val selectedDestination: WizardExportDestination?,
        val isExporting: Boolean,
        val documentJson: String,
        val errorMessage: String? = null,
    ) : ArtifactExportSheetState()
}
