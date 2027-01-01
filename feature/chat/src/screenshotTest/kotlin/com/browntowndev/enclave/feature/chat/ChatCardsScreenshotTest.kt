package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.testing.rememberPreviewImageLoader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.components.WebSearchSourceRow
import com.browntowndev.enclave.feature.chat.TtsPlaybackState
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponseCallbacks
import com.browntowndev.enclave.feature.chat.components.assistantresponse.ArtifactCard
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponseActionRow
import com.browntowndev.enclave.feature.chat.components.assistantresponse.CompletedStepRow

/** Both-family goldens for migrated chat card/row surfaces (ENC-419). */
@PreviewTest
@Preview(name = "ChatStepRow Tonal Light", showBackground = true)
@Composable
fun ChatStepRowTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatStepRowSample()
    }
}

@PreviewTest
@Preview(name = "ChatStepRow Tonal Dark", showBackground = true)
@Composable
fun ChatStepRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatStepRowSample()
    }
}

@Composable
private fun ChatStepRowSample() {
    Column(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp)) {
        CompletedStepRow(
            stepName = "Draft 1",
            stepOutput = "Sample council step output for preview.",
            indicatorState = IndicatorState.Complete(thinkingData = null),
            onClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "ChatArtifactCard Tonal Light", showBackground = true)
@Composable
fun ChatArtifactCardTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatArtifactCardSample()
    }
}

@PreviewTest
@Preview(name = "ChatArtifactCard Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatArtifactCardSample()
    }
}

@Composable
private fun ChatArtifactCardSample() {
    Column(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp)) {
        ArtifactCard(
            card =
                ArtifactCardUiModel(
                    artifactId = "1",
                    title = "Quarterly Plan",
                    documentJson = "{}",
                    badgeLabel = "PDF",
                    metaLine = "PDF \u00B7 212 KB \u00B7 Edited 2h ago",
                    libraryItemId = "1",
                    mimeType = "application/pdf",
                ),
            onClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "ChatArtifactCardPreviews Tonal Light", showBackground = true)
@Composable
fun ChatArtifactCardPreviewsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatArtifactCardPdfSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardPreviews Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardPreviewsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatArtifactCardPdfSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardHtml Tonal Light", showBackground = true)
@Composable
fun ChatArtifactCardHtmlTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatArtifactCardHtmlSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardHtml Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardHtmlTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatArtifactCardHtmlSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardImage Tonal Light", showBackground = true)
@Composable
fun ChatArtifactCardImageTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatArtifactCardImageSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardImage Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardImageTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatArtifactCardImageSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardOffice Tonal Light", showBackground = true)
@Composable
fun ChatArtifactCardOfficeTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatArtifactCardOfficeSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardOffice Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardOfficeTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatArtifactCardOfficeSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardSheets Tonal Light", showBackground = true)
@Composable
fun ChatArtifactCardSheetsTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatArtifactCardSheetsSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardSheets Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardSheetsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatArtifactCardSheetsSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardDeck Tonal Light", showBackground = true)
@Composable
fun ChatArtifactCardDeckTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatArtifactCardDeckSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardDeck Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardDeckTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatArtifactCardDeckSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardExcerpt Tonal Light", showBackground = true)
@Composable
fun ChatArtifactCardExcerptTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatArtifactCardExcerptSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardExcerpt Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardExcerptTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatArtifactCardExcerptSample() }
}

/** One square card per scene so no golden clips at device height (ENC-1277). */
@Composable
private fun ChatCardScene(card: ArtifactCardUiModel) {
    rememberPreviewImageLoader()
    Column(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp)) {
        ArtifactCard(card = card, onClick = {})
    }
}

@Composable
private fun ChatArtifactCardPdfSample() {
    ChatCardScene(
        ArtifactCardUiModel(
            artifactId = "pdf-1",
            title = "Budget Report",
            documentJson = "{}",
            badgeLabel = "PDF",
            metaLine = "PDF \u00B7 212 KB \u00B7 Edited 2h ago",
            libraryItemId = "pdf-1",
            previewUri = "file:///preview/pdf.png",
            mimeType = "application/pdf",
            previewContentScale = ContentScale.Fit,
        ),
    )
}

@Composable
private fun ChatArtifactCardHtmlSample() {
    ChatCardScene(
        ArtifactCardUiModel(
            artifactId = "html-1",
            title = "Living Dashboard",
            documentJson = "{}",
            badgeLabel = "HTML",
            metaLine = "HTML \u00B7 48 KB \u00B7 Edited 1d ago",
            libraryItemId = "html-1",
            previewUri = "file:///preview/html.png",
            mimeType = "text/html",
            previewIcon = LibraryPreviewTileIcon.WEB,
            previewContentScale = ContentScale.Fit,
        ),
    )
}

@Composable
private fun ChatArtifactCardImageSample() {
    ChatCardScene(
        ArtifactCardUiModel(
            artifactId = "img-1",
            title = "Sketch",
            documentJson = "{}",
            badgeLabel = "IMG",
            metaLine = "IMG \u00B7 1.2 MB \u00B7 Edited 3d ago",
            libraryItemId = "img-1",
            previewUri = "file:///preview/img.png",
            mimeType = "image/png",
            previewIcon = LibraryPreviewTileIcon.IMAGE,
        ),
    )
}

@Composable
private fun ChatArtifactCardOfficeSample() {
    ChatCardScene(
        ArtifactCardUiModel(
            artifactId = "docx-1",
            title = "Contract Draft",
            documentJson = "{}",
            badgeLabel = "DOCX",
            metaLine = "DOCX \u00B7 96 KB \u00B7 Edited 5m ago",
            libraryItemId = "docx-1",
            previewUri = "file:///preview/docx.png",
            previewContentScale = ContentScale.Fit,
            mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        ),
    )
}

@Composable
private fun ChatArtifactCardSheetsSample() {
    ChatCardScene(
        ArtifactCardUiModel(
            artifactId = "xlsx-1",
            title = "Forecast",
            documentJson = "{}",
            badgeLabel = "XLSX",
            metaLine = "XLSX \u00B7 64 KB \u00B7 Edited 5m ago",
            libraryItemId = "xlsx-1",
            previewUri = "file:///preview/xlsx.png",
            previewContentScale = ContentScale.Fit,
            mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        ),
    )
}

@Composable
private fun ChatArtifactCardDeckSample() {
    ChatCardScene(
        ArtifactCardUiModel(
            artifactId = "pptx-1",
            title = "Quarterly Deck",
            documentJson = "{}",
            badgeLabel = "PPTX",
            metaLine = "PPTX \u00B7 1.8 MB \u00B7 Edited 5m ago",
            libraryItemId = "pptx-1",
            previewUri = "file:///preview/pptx.png",
            previewContentScale = ContentScale.Fit,
            mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        ),
    )
}

@Composable
private fun ChatArtifactCardExcerptSample() {
    ChatCardScene(
        ArtifactCardUiModel(
            artifactId = "md-1",
            title = "Release Notes",
            documentJson = "{}",
            badgeLabel = "MD",
            metaLine = "MD \u00B7 12 KB \u00B7 Edited 1h ago",
            libraryItemId = "md-1",
            previewIcon = LibraryPreviewTileIcon.TEXT,
            mimeType = "text/markdown",
            excerpt = "Sync fixes and cache notes for files.",
        ),
    )
}

@PreviewTest
@Preview(name = "ChatWebSearchRow Tonal Light", showBackground = true)
@Composable
fun ChatWebSearchRowTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatWebSearchRowSample()
    }
}

@PreviewTest
@Preview(name = "ChatWebSearchRow Tonal Dark", showBackground = true)
@Composable
fun ChatWebSearchRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatWebSearchRowSample()
    }
}

@Composable
private fun ChatWebSearchRowSample() {
    Column(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp)) {
        WebSearchSourceRow(
            source =
                WebSearchSourceUi(
                    title = "Compose Screenshot Testing",
                    url = "https://developer.android.com/studio/preview/compose-screenshot-tests",
                    content = "Preview screenshot tests render both theme families.",
                    extracted = true,
                ),
            onClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "AssistantResponseActionRow Tonal Light", showBackground = true)
@Composable
fun AssistantResponseActionRowTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        AssistantResponseActionRowSample()
    }
}

@PreviewTest
@Preview(name = "AssistantResponseActionRow Tonal Dark", showBackground = true)
@Composable
fun AssistantResponseActionRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        AssistantResponseActionRowSample()
    }
}

@Composable
private fun AssistantResponseActionRowSample() {
    Column(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(start = 16.dp)) {
        AssistantResponseActionRow(
            message =
                ChatMessage(
                    id = "m-1",
                    chatId = "c-1",
                    role = MessageRole.Assistant,
                    content = ContentUi(text = "Sample response text"),
                    formattedTimestamp = "10:32 AM",
                    indicatorState = IndicatorState.Complete(thinkingData = null),
                    webSearchSources =
                        listOf(
                            WebSearchSourceUi(
                                title = "Example Source",
                                url = "https://example.com",
                                content = "Snippet",
                                extracted = true,
                            ),
                        ),
                ),
            contentText = "Sample response text",
            isComplete = true,
            ttsPlayback =
                TtsPlaybackState(
                    hasTtsProviderAssigned = true,
                    isPlayingTts = false,
                    isLoadingTts = false,
                    isPausedTts = false,
                ),
            callbacks =
                AssistantResponseCallbacks(
                    onPlayAudio = {},
                    onPauseAudio = {},
                    onArtifactCardClick = { _, _ -> },
                    onNavigateToStudio = { _, _, _, _ -> },
                    onShareClick = {},
                    onShowSources = {},
                    onStatsClick = {},
                    onOpenToolCallsSheet = {},
                ),
        )
    }
}

@PreviewTest
@Preview(name = "ChatArtifactCardDeleted Tonal Light", showBackground = true)
@Composable
fun ChatArtifactCardDeletedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) { ChatArtifactCardDeletedSample() }
}

@PreviewTest
@Preview(name = "ChatArtifactCardDeleted Tonal Dark", showBackground = true)
@Composable
fun ChatArtifactCardDeletedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) { ChatArtifactCardDeletedSample() }
}

@Composable
private fun ChatArtifactCardDeletedSample() {
    Column(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceBase).padding(16.dp)) {
        ArtifactCard(
            card =
                ArtifactCardUiModel(
                    artifactId = "deleted-1",
                    title = "Quarterly Plan",
                    documentJson = "{}",
                    badgeLabel = "PDF",
                    metaLine = "Deleted",
                    libraryItemId = "deleted-1",
                    mimeType = "application/pdf",
                    isDeleted = true,
                ),
            onClick = {},
        )
    }
}
